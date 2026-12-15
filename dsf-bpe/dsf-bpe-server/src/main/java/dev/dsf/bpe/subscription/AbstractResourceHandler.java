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
package dev.dsf.bpe.subscription;

import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Optional;

import org.operaton.bpm.engine.RepositoryService;
import org.operaton.bpm.engine.repository.ProcessDefinition;

import ca.uhn.fhir.context.FhirContext;
import ca.uhn.fhir.parser.IParser;
import dev.dsf.bpe.api.plugin.ProcessIdAndVersion;
import dev.dsf.bpe.api.plugin.ProcessPlugin;
import dev.dsf.bpe.plugin.ProcessPluginManager;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response.Status;

public abstract class AbstractResourceHandler
{
	protected final RepositoryService repositoryService;

	private final ProcessPluginManager processPluginManager;
	private final FhirContext fhirContext;

	/**
	 * @param repositoryService
	 *            not <code>null</code>
	 * @param processPluginManager
	 *            not <code>null</code>
	 * @param fhirContext
	 *            not <code>null</code>
	 */
	public AbstractResourceHandler(RepositoryService repositoryService, ProcessPluginManager processPluginManager,
			FhirContext fhirContext)
	{
		this.repositoryService = Objects.requireNonNull(repositoryService, "repositoryService");
		this.processPluginManager = Objects.requireNonNull(processPluginManager, "processPluginManager");
		this.fhirContext = Objects.requireNonNull(fhirContext, "fhirContext");
	}

	protected final IParser newJsonParser()
	{
		IParser p = fhirContext.newJsonParser();
		p.setStripVersionsFromReferences(false);
		p.setOverrideResourceIdWithBundleEntryFullUrl(false);
		return p;
	}

	protected final Optional<ProcessPlugin> getProcessPlugin(ProcessDefinition processDefinition)
	{
		return processPluginManager.getProcessPlugin(ProcessIdAndVersion.fromDefinition(processDefinition));
	}

	protected final boolean isTransient(Exception e)
	{
		if (e instanceof WebApplicationException w)
			return isTransientStatusCode(w);
		else if (e instanceof ProcessingException)
		{
			Throwable cause = e;
			if (isTransientCause(cause))
				return true;

			while (cause.getCause() != null)
			{
				cause = cause.getCause();
				if (isTransientCause(cause))
					return true;
			}
		}

		return false;
	}

	private boolean isTransientStatusCode(WebApplicationException e)
	{
		return Status.Family.SERVER_ERROR.equals(e.getResponse().getStatusInfo().getFamily())
				&& !EnumSet.of(Status.NOT_IMPLEMENTED, Status.HTTP_VERSION_NOT_SUPPORTED)
						.contains(e.getResponse().getStatusInfo());
	}

	private boolean isTransientCause(Throwable cause)
	{
		return cause instanceof SocketTimeoutException || cause instanceof UnknownHostException
				|| cause instanceof SocketException;
	}
}
