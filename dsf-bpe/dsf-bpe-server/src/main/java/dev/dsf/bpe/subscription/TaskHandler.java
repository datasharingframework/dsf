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

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.StringType;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.ParameterComponent;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.operaton.bpm.engine.MismatchingMessageCorrelationException;
import org.operaton.bpm.engine.ProcessEngineException;
import org.operaton.bpm.engine.RepositoryService;
import org.operaton.bpm.engine.RuntimeService;
import org.operaton.bpm.engine.repository.ProcessDefinition;
import org.operaton.bpm.engine.runtime.MessageCorrelationBuilder;
import org.operaton.bpm.engine.runtime.ProcessInstance;
import org.operaton.bpm.engine.runtime.ProcessInstanceQuery;
import org.operaton.bpm.engine.variable.value.PrimitiveValue;
import org.operaton.bpm.model.bpmn.BpmnModelInstance;
import org.operaton.bpm.model.bpmn.instance.MessageEventDefinition;
import org.operaton.bpm.model.bpmn.instance.StartEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ca.uhn.fhir.context.FhirContext;
import dev.dsf.bpe.api.Constants;
import dev.dsf.bpe.api.plugin.ProcessPlugin;
import dev.dsf.bpe.client.dsf.WebserviceClient;
import dev.dsf.bpe.plugin.ProcessPluginManager;
import jakarta.ws.rs.WebApplicationException;

public class TaskHandler extends AbstractResourceHandler implements ResourceHandler<Task>
{
	private static final Logger logger = LoggerFactory.getLogger(TaskHandler.class);

	private static final String INSTANTIATES_CANONICAL_PATTERN_STRING = "(?<processUrl>http[s]{0,1}://(?<domain>(?:(?:[a-zA-Z0-9][a-zA-Z0-9-]{0,61}[a-zA-Z0-9])\\.)+(?:[a-zA-Z0-9]{1,63}))"
			+ "/bpe/Process/(?<processName>[a-zA-Z0-9-]+))\\|(?<processVersion>\\d+\\.\\d+)$";
	private static final Pattern INSTANTIATES_CANONICAL_PATTERN = Pattern
			.compile(INSTANTIATES_CANONICAL_PATTERN_STRING);

	private static final class ProcessNotFoundException extends ProcessEngineException
	{
		private static final long serialVersionUID = 1L;

		private final String startMessageName;

		ProcessNotFoundException(String processDomain, String processDefinitionKey, String processVersion,
				String startMessageName)
		{
			super(toMessage(processDomain, processDefinitionKey, processVersion, startMessageName));
			this.startMessageName = startMessageName;
		}

		private static String toMessage(String processDomain, String processDefinitionKey, String processVersion,
				String startMessageName)
		{
			Objects.requireNonNull(processDomain, "processDomain");
			Objects.requireNonNull(processDefinitionKey, "processDefinitionKey");

			if (processVersion != null && !processVersion.isBlank())
			{
				if (startMessageName != null && !startMessageName.isBlank())
					return "Process with id '" + processDomain + "_" + processDefinitionKey + "', version '"
							+ processVersion + "' and start message-name '" + startMessageName + "' not found";
				else
					return "Process with id: '" + processDomain + "_" + processDefinitionKey + "' and version '"
							+ processVersion + "' not found";
			}
			else
			{
				if (startMessageName != null && !startMessageName.isBlank())
					return "Process with id: '" + processDomain + "_" + processDefinitionKey
							+ "' and start message-name: '" + startMessageName + "' not found";
				else
					return "Process with id: '" + processDomain + "_" + processDefinitionKey + "' not found";
			}
		}

		String getShortMessage()
		{
			if (startMessageName != null && !startMessageName.isBlank())
				return "Process with start message-name '" + startMessageName + "' not found";
			else
				return "Process not found";
		}
	}

	private final RuntimeService runtimeService;
	private final WebserviceClient webserviceClient;

	/**
	 * @param repositoryService
	 *            not <code>null</code>
	 * @param processPluginManager
	 *            not <code>null</code>
	 * @param fhirContext
	 *            not <code>null</code>
	 * @param runtimeService
	 *            not <code>null</code>
	 * @param webserviceClient
	 *            not <code>null</code>
	 */
	public TaskHandler(RepositoryService repositoryService, ProcessPluginManager processPluginManager,
			FhirContext fhirContext, RuntimeService runtimeService, WebserviceClient webserviceClient)
	{
		super(repositoryService, processPluginManager, fhirContext);

		this.runtimeService = Objects.requireNonNull(runtimeService, "runtimeService");
		this.webserviceClient = Objects.requireNonNull(webserviceClient, "webserviceClient");
	}

	@Override
	public void onResource(Task task)
	{
		Objects.requireNonNull(task, "task");
		Objects.requireNonNull(task.getInstantiatesCanonical(), "task.instantiatesCanonical");

		try
		{
			// businessKey is required even if we update the task with status failed
			String businessKey = getFirstBpmnMessageInputParameter(task, Constants.BPMN_MESSAGE_BUSINESS_KEY);
			if (businessKey == null)
			{
				businessKey = UUID.randomUUID().toString();
				logger.debug("Adding business-key {} to Task with id {}", businessKey, task.getIdElement().getIdPart());
				task.addInput().setType(new CodeableConcept().addCoding(new Coding()
						.setSystem(Constants.BPMN_MESSAGE_URL).setCode(Constants.BPMN_MESSAGE_BUSINESS_KEY)))
						.setValue(new StringType(businessKey));
			}

			if (!TaskStatus.REQUESTED.equals(task.getStatus()))
				throw new IllegalArgumentException("Task.status != " + TaskStatus.REQUESTED.toCode());

			Matcher matcher = INSTANTIATES_CANONICAL_PATTERN.matcher(task.getInstantiatesCanonical());
			if (!matcher.matches())
				throw new IllegalStateException("InstantiatesCanonical of Task with id "
						+ task.getIdElement().getIdPart() + " does not match " + INSTANTIATES_CANONICAL_PATTERN_STRING);

			String processDomain = matcher.group("domain").replace(".", "");
			String processDefinitionKey = matcher.group("processName");
			String processVersion = matcher.group("processVersion");

			ProcessDefinition processDefinition = getProcessDefinition(processDomain, processDefinitionKey,
					processVersion);

			if (processDefinition == null)
				throw new ProcessNotFoundException(processDomain, processDefinitionKey, processVersion, null);

			Optional<ProcessPlugin> processPlugin = getProcessPlugin(processDefinition);

			if (processPlugin.isEmpty())
				throw new ProcessNotFoundException(processDomain, processDefinitionKey, processVersion, null);

			String messageName = getFirstBpmnMessageInputParameter(task, Constants.BPMN_MESSAGE_MESSAGE_NAME);
			String correlationKey = getFirstBpmnMessageInputParameter(task, Constants.BPMN_MESSAGE_CORRELATION_KEY);

			try
			{
				task.setStatus(Task.TaskStatus.INPROGRESS);
				task = webserviceClient.update(task);
			}
			catch (Exception e)
			{
				logger.debug("Unable to update Task with id {} to Task.status in-progress",
						task.getIdElement().getIdPart(), e);

				if (e instanceof WebApplicationException w)
				{
					logger.warn("Unable to update Task with id {} to Task.status in-progress, response status {} {}",
							task.getIdElement().getIdPart(), w.getResponse().getStatusInfo().getStatusCode(),
							w.getResponse().getStatusInfo().getReasonPhrase());
				}
				else
				{
					logger.warn("Unable to update Task with id {} to Task.status in-progress: {} - {}",
							task.getIdElement().getIdPart(), e.getClass().getName(), e.getMessage());
				}

				// Task handling has not started, we can throw to trigger a websocket reconnect
				if (isTransient(e))
					throw new ReconnectException(e);
				else
				{
					updateTaskFailed(task, e);
					return;
				}
			}

			PrimitiveValue<?> fhirTaskVariable = processPlugin.get()
					.createFhirTaskVariable(newJsonParser().encodeResourceToString(task));
			Map<String, Object> variables = Map.of(Constants.TASK_VARIABLE, fhirTaskVariable);

			onMessage(businessKey, correlationKey, processDomain, processDefinitionKey, processVersion, messageName,
					processDefinition.getId(), variables);
		}
		catch (ReconnectException e)
		{
			throw e;
		}
		catch (MismatchingMessageCorrelationException e)
		{
			logger.debug("Unable to handle Task with id {}", task.getIdElement().getIdPart(), e);
			logger.warn("Unable to handle Task with id {}: {} - {}", task.getIdElement().getIdPart(),
					e.getClass().getName(), e.getMessage());

			updateTaskFailed(task, "Unable to correlate Task");
		}
		catch (ProcessNotFoundException e)
		{
			logger.debug("Unable to handle Task with id {}", task.getIdElement().getIdPart(), e);
			logger.warn("Unable to handle Task with id {}: {} - {}", task.getIdElement().getIdPart(),
					e.getClass().getName(), e.getMessage());

			updateTaskFailed(task, e.getShortMessage());
		}
		catch (Exception e)
		{
			logger.debug("Unable to handle Task with id {}", task.getIdElement().getIdPart(), e);
			logger.error("Unable to handle Task with id {}: {} - {}", task.getIdElement().getIdPart(),
					e.getClass().getName(), e.getMessage());

			updateTaskFailed(task, e);
		}
	}

	private void updateTaskFailed(Task task, Exception e)
	{
		updateTaskFailed(task, e.getClass().getName() + ": " + e.getMessage());
	}

	private void updateTaskFailed(Task task, String message)
	{
		task.addOutput()
				.setType(new CodeableConcept().addCoding(
						new Coding().setSystem(Constants.BPMN_MESSAGE_URL).setCode(Constants.BPMN_MESSAGE_ERROR)))
				.setValue(new StringType(message));
		task.setStatus(Task.TaskStatus.FAILED);

		try
		{
			webserviceClient.update(task);
		}
		catch (Exception e)
		{
			logger.debug("Unable to update Task with id {} to Task.status failed", task.getIdElement().getIdPart(), e);

			if (e instanceof WebApplicationException w)
			{
				logger.warn("Unable to update Task with id {} to Task.status failed, response status {} {}",
						task.getIdElement().getIdPart(), w.getResponse().getStatusInfo().getStatusCode(),
						w.getResponse().getStatusInfo().getReasonPhrase());
			}
			else
			{
				logger.error("Unable to update Task with id {} to Task.status failed: {} - {}",
						task.getIdElement().getIdPart(), e.getClass().getName(), e.getMessage());
			}
		}
	}

	private String getFirstBpmnMessageInputParameter(Task task, String code)
	{
		if (task == null || code == null)
			return null;

		return task.getInput().stream().filter(ParameterComponent::hasType)
				.filter(c -> c.getType().getCoding().stream()
						.anyMatch(co -> co != null && Objects.equals(Constants.BPMN_MESSAGE_URL, co.getSystem())
								&& Objects.equals(code, co.getCode())))
				.filter(ParameterComponent::hasValue).map(ParameterComponent::getValue)
				.filter(v -> v instanceof StringType).map(v -> (StringType) v).map(StringType::getValue).findFirst()
				.orElse(null);
	}

	/**
	 * @param businessKey
	 *            may be <code>null</code>
	 * @param correlationKey
	 *            may be <code>null</code>
	 * @param processDomain
	 *            not <code>null</code>
	 * @param processDefinitionKey
	 *            not <code>null</code>
	 * @param processVersion
	 *            not <code>null</code>
	 * @param messageName
	 *            not <code>null</code>
	 * @param processDefinitionId
	 *            not <code>null</code>
	 * @param variables
	 *            may be <code>null</code>
	 */
	protected void onMessage(String businessKey, String correlationKey, String processDomain,
			String processDefinitionKey, String processVersion, String messageName, String processDefinitionId,
			Map<String, Object> variables)
	{
		// businessKey may be null
		// correlationKey may be null
		Objects.requireNonNull(processDomain, "processDomain");
		Objects.requireNonNull(processDefinitionKey, "processDefinitionKey");
		Objects.requireNonNull(processVersion, "processVersion");
		Objects.requireNonNull(messageName, "messageName");
		Objects.requireNonNull(processDefinitionId, "processDefinitionId");

		if (variables == null)
			variables = Map.of();

		if (businessKey == null)
		{
			runtimeService.startProcessInstanceByMessageAndProcessDefinitionId(messageName, processDefinitionId,
					UUID.randomUUID().toString(), variables);
		}
		else
		{
			List<ProcessInstance> instances = getProcessInstanceQuery(processDefinitionId, businessKey).list();
			List<ProcessInstance> instancesWithAlternativeBusinessKey = getAlternativeProcessInstanceQuery(
					processDefinitionId, businessKey).list();

			if (instances.size() + instancesWithAlternativeBusinessKey.size() > 1)
				logger.warn("instance-ids {}",
						Stream.concat(instances.stream(), instancesWithAlternativeBusinessKey.stream())
								.map(ProcessInstance::getId).collect(Collectors.joining(", ", "[", "]")));

			if (instances.size() + instancesWithAlternativeBusinessKey.size() <= 0)
			{
				BpmnModelInstance model = repositoryService.getBpmnModelInstance(processDefinitionId);
				Collection<StartEvent> startEvents = model == null ? List.of()
						: model.getModelElementsByType(StartEvent.class);
				Stream<String> startEventMesssageNames = startEvents.stream().flatMap(e ->
				{
					Collection<MessageEventDefinition> m = e.getChildElementsByType(MessageEventDefinition.class);
					return m == null ? Stream.empty() : m.stream();
				}).map(d -> d.getMessage().getName());

				if (startEventMesssageNames.anyMatch(m -> m.equals(messageName)))
				{
					runtimeService.createMessageCorrelation(messageName).processDefinitionId(processDefinitionId)
							.processInstanceBusinessKey(businessKey).setVariables(variables).correlateStartMessage();
				}
				else
					throw new ProcessNotFoundException(processDomain, processDefinitionKey, processVersion,
							messageName);
			}
			else
			{
				MessageCorrelationBuilder correlation;

				if (instances.size() > 0)
					correlation = runtimeService.createMessageCorrelation(messageName).setVariables(variables)
							.processInstanceBusinessKey(businessKey);
				else
					correlation = runtimeService.createMessageCorrelation(messageName).setVariables(variables)
							.processInstanceVariableEquals(Constants.ALTERNATIVE_BUSINESS_KEY, businessKey);

				if (correlationKey != null)
					correlation = correlation.localVariableEquals(Constants.CORRELATION_KEY, correlationKey);

				// throws MismatchingMessageCorrelationException - if none or more than one execution or process
				// definition is matched by the correlation
				correlation.correlate();
			}
		}
	}

	private static final Comparator<ProcessDefinition> BY_TENANT_ID_ASC_NULL_FIRST = (p1, p2) ->
	{
		String t1 = p1.getTenantId(), t2 = p2.getTenantId();

		if (t1 == null)
			return -1;
		if (t2 == null)
			return 1;

		return t1.compareTo(t2);
	};

	private ProcessDefinition getProcessDefinition(String processDomain, String processDefinitionKey,
			String processVersion)
	{
		if (processVersion != null && !processVersion.isBlank())
			return repositoryService.createProcessDefinitionQuery().active()
					.processDefinitionKey(processDomain + "_" + processDefinitionKey).versionTag(processVersion).list()
					.stream().max(BY_TENANT_ID_ASC_NULL_FIRST.thenComparing(ProcessDefinition::getVersion))
					.orElse(null);
		else
			return repositoryService.createProcessDefinitionQuery().active()
					.processDefinitionKey(processDomain + "_" + processDefinitionKey).latestVersion().singleResult();
	}

	private ProcessInstanceQuery getProcessInstanceQuery(String processDefinitionId, String businessKey)
	{
		return runtimeService.createProcessInstanceQuery().processDefinitionId(processDefinitionId)
				.processInstanceBusinessKey(businessKey);
	}

	private ProcessInstanceQuery getAlternativeProcessInstanceQuery(String processDefinitionId, String businessKey)
	{
		return runtimeService.createProcessInstanceQuery().processDefinitionId(processDefinitionId)
				.variableValueEquals(Constants.ALTERNATIVE_BUSINESS_KEY, businessKey);
	}
}
