/*
 * Copyright 2018-2025 Heilbronn University of Applied Sciences
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.dsf.common.db.migration;

import java.io.ByteArrayOutputStream;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.apache.commons.dbcp2.BasicDataSource;
import org.postgresql.Driver;
import org.postgresql.util.PSQLException;
import org.postgresql.util.PSQLState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import liquibase.Contexts;
import liquibase.LabelExpression;
import liquibase.Scope;
import liquibase.changelog.ChangeLogParameters;
import liquibase.command.CommandScope;
import liquibase.command.core.ReleaseLocksCommandStep;
import liquibase.command.core.UpdateCommandStep;
import liquibase.command.core.helpers.DatabaseChangelogCommandStep;
import liquibase.command.core.helpers.DbUrlConnectionArgumentsCommandStep;
import liquibase.configuration.AbstractMapConfigurationValueProvider;
import liquibase.configuration.LiquibaseConfiguration;
import liquibase.database.Database;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import liquibase.ui.LoggerUIService;

public final class DbMigrator
{
	private static final Logger logger = LoggerFactory.getLogger(DbMigrator.class);

	@FunctionalInterface
	public static interface RunnableWithException
	{
		void run() throws Exception;
	}

	private static final class LiquibaseConfigProvider extends AbstractMapConfigurationValueProvider
	{
		static final String LIQUIBASE_CHANGELOGLOCK_WAIT_TIME = "liquibase.changelogLockWaitTimeInMinutes";

		final Map<String, Object> map = new HashMap<>();

		LiquibaseConfigProvider(long changelogLockWaitTimeInMinutes)
		{
			map.put(LIQUIBASE_CHANGELOGLOCK_WAIT_TIME, changelogLockWaitTimeInMinutes);
		}

		@Override
		public int getPrecedence()
		{
			return 350;
		}

		@Override
		protected Map<?, ?> getMap()
		{
			return map;
		}

		@Override
		protected String getSourceDescription()
		{
			return "DSF config";
		}
	}

	private final DbMigratorConfig config;

	public DbMigrator(DbMigratorConfig config)
	{
		this.config = config;
	}

	public void migrate() throws Exception
	{
		Scope.child(Scope.Attr.ui, new LoggerUIService(), () ->
		{
			try (BasicDataSource dataSource = new BasicDataSource())
			{
				dataSource.setDriverClassName(Driver.class.getName());
				dataSource.setUrl(config.getDbUrl());
				dataSource.setUsername(config.getDbLiquibaseUsername());
				dataSource.setPassword(toString(config.getDbLiquibasePassword()));

				LiquibaseConfiguration liquibaseConfiguration = Scope.getCurrentScope()
						.getSingleton(LiquibaseConfiguration.class);
				liquibaseConfiguration.registerProvider(new LiquibaseConfigProvider(config.getLiquibaseLockWaitTime()));

				try (Connection connection = dataSource.getConnection())
				{
					Database database = DatabaseFactory.getInstance()
							.findCorrectDatabaseImplementation(new JdbcConnection(connection));

					if (config.forceLiquibaseUnlock())
					{
						ByteArrayOutputStream output = new ByteArrayOutputStream();
						CommandScope unlockCommand = new CommandScope(ReleaseLocksCommandStep.COMMAND_NAME);
						unlockCommand.addArgumentValue(DbUrlConnectionArgumentsCommandStep.DATABASE_ARG, database);
						unlockCommand.setOutput(output);

						logger.warn("Unlocking DB for migration ...");
						unlockCommand.execute();

						Arrays.stream(output.toString(StandardCharsets.UTF_8).split("[\r\n]+"))
								.filter(row -> !row.isBlank()).forEach(row -> logger.debug("{}", row));
						logger.warn("Unlocking DB for migration [Done]");
					}

					ChangeLogParameters changeLogParameters = new ChangeLogParameters(database);
					config.getChangeLogParameters().forEach(changeLogParameters::set);

					ByteArrayOutputStream output = new ByteArrayOutputStream();
					CommandScope updateCommand = new CommandScope(UpdateCommandStep.COMMAND_NAME);
					updateCommand.addArgumentValue(DbUrlConnectionArgumentsCommandStep.DATABASE_ARG, database);
					updateCommand.addArgumentValue(UpdateCommandStep.CHANGELOG_FILE_ARG, config.getChangelogFile());
					updateCommand.addArgumentValue(UpdateCommandStep.CONTEXTS_ARG, new Contexts().toString());
					updateCommand.addArgumentValue(UpdateCommandStep.LABEL_FILTER_ARG,
							new LabelExpression().getOriginalString());
					updateCommand.addArgumentValue(DatabaseChangelogCommandStep.CHANGELOG_PARAMETERS,
							changeLogParameters);
					updateCommand.setOutput(output);

					logger.info("Executing DB migration ...");
					updateCommand.execute();

					Arrays.stream(output.toString(StandardCharsets.UTF_8).split("[\r\n]+"))
							.filter(row -> !row.isBlank()).forEach(row -> logger.debug("{}", row));
					logger.info("Executing DB migration [Done]");
				}
			}
			catch (SQLException e)
			{
				logger.warn("Error while accessing db: {}", e.getMessage());
				throw e;
			}
			catch (Exception e)
			{
				logger.warn("Error while running liquibase: {}", e.getMessage());
				throw e;
			}
		});
	}

	private String toString(char[] password)
	{
		return password == null ? null : String.valueOf(password);
	}

	public static void retryOnConnectException(int times, RunnableWithException runnable)
	{
		if (times <= 0)
			return;

		try
		{
			runnable.run();
		}
		catch (Exception e)
		{
			Throwable cause = getRootCause(e);
			logger.warn("Error while running liquibase, {} - {}", cause.getClass().getName(), cause.getMessage());

			if (isRetryException(e) && times > 1)
			{
				Duration retryTimeout = getRetryTimeout(cause);
				logger.warn("Trying again in {}s", retryTimeout.toSeconds());
				try
				{
					Thread.sleep(retryTimeout);
				}
				catch (InterruptedException i)
				{
					logger.warn("Thread interrupted; not trying again");
					Thread.currentThread().interrupt();
					e.addSuppressed(i);

					throw wrap(e);
				}
				retryOnConnectException(--times, runnable);
			}
			else
			{
				logger.error("Error while running liquibase: {}", e.getMessage());
				throw wrap(e);
			}
		}
	}

	private static RuntimeException wrap(Exception e)
	{
		return e instanceof RuntimeException r ? r : new RuntimeException(e);
	}

	private static boolean isRetryException(Exception e)
	{
		if (e instanceof SQLException && e.getCause() instanceof PSQLException p)
		{
			if (PSQLState.isConnectionError(p.getSQLState()))
				return true;

			// starting up / recovering / shutting down
			else if ("57P03".equals(p.getSQLState()))
				return true;

			// restarting after shutdown or crash
			else if ("57P01".equals(p.getSQLState()) || "57P02".equals(p.getSQLState()))
				return true;
		}

		return false;
	}

	private static Throwable getRootCause(Exception e)
	{
		Throwable cause = e;
		while (cause.getCause() != null)
			cause = cause.getCause();

		return cause;
	}

	private static Duration getRetryTimeout(Throwable e)
	{
		if (e instanceof UnknownHostException)
			return Duration.ofSeconds(10);
		else
			return Duration.ofSeconds(5);
	}
}
