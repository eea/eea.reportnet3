package org.eea.dataflow.integration.executor.fme.service.impl;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.eea.dataflow.integration.executor.fme.domain.FMEAsyncJob;
import org.eea.dataflow.integration.executor.fme.domain.FMECollection;
import org.eea.dataflow.integration.executor.fme.domain.FileSubmitResult;
import org.eea.dataflow.integration.executor.fme.domain.Directive;
import org.eea.dataflow.integration.executor.fme.domain.NMDirectives;
import org.eea.dataflow.integration.executor.fme.domain.PublishedParameter;
import org.eea.dataflow.integration.executor.fme.domain.SubmitResult;
import org.eea.dataflow.integration.executor.fme.mapper.FMECollectionMapper;
import org.eea.dataflow.integration.executor.fme.service.FMECommunicationService;
import org.eea.dataflow.persistence.domain.FMEJob;
import org.eea.dataflow.persistence.domain.FMEUser;
import org.eea.dataflow.persistence.repository.FMEJobRepository;
import org.eea.dataflow.persistence.repository.FMEUserRepository;
import org.eea.dataflow.service.DataflowService;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.exception.EEAForbiddenException;
import org.eea.exception.EEAUnauthorizedException;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.orchestrator.JobController.JobControllerZuul;
import org.eea.interfaces.controller.ums.UserManagementController.UserManagementControllerZull;
import org.eea.interfaces.vo.dataflow.DataFlowVO;
import org.eea.interfaces.vo.dataflow.enums.FMEJobstatus;
import org.eea.interfaces.vo.dataset.DataSetMetabaseVO;
import org.eea.interfaces.vo.integration.fme.FMECollectionVO;
import org.eea.interfaces.vo.lock.enums.LockSignature;
import org.eea.interfaces.vo.orchestrator.JobVO;
import org.eea.interfaces.vo.orchestrator.enums.JobStatusEnum;
import org.eea.interfaces.vo.recordstore.enums.ProcessStatusEnum;
import org.eea.interfaces.vo.recordstore.enums.ProcessTypeEnum;
import org.eea.interfaces.vo.ums.TokenVO;
import org.eea.kafka.domain.EventType;
import org.eea.kafka.domain.NotificationVO;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.lock.service.LockService;
import org.eea.security.jwt.utils.AuthenticationDetails;
import org.eea.security.jwt.utils.EeaUserDetails;
import org.eea.utils.LiteralConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * The Class FMECommunicationServiceImpl.
 */
@Service
public class FMECommunicationServiceImpl implements FMECommunicationService {

  /** The Constant LOG. */
  private static final Logger LOG = LoggerFactory.getLogger(FMECommunicationServiceImpl.class);

  /** The Constant APPLICATION_JSON: {@value}. */
  private static final String APPLICATION_JSON = "application/json";

  /** The Constant CONTENT_TYPE: {@value}. */
  private static final String CONTENT_TYPE = "Content-Type";

  /** The Constant ACCEPT: {@value}. */
  private static final String ACCEPT = "Accept";

  /** Allowed FME repository names: letters, digits, '.', '_', '~', space, '-'; not "." or "..". */
  private static final Pattern REPOSITORY_NAME_PATTERN =
      Pattern.compile("^(?!\\.{1,2}$)[\\p{L}\\p{N}._~ -]+$");

  /** The fme host. */
  @Value("${integration.fme.host}")
  private String fmeHost;

  /** The fme scheme. */
  @Value("${integration.fme.scheme}")
  private String fmeScheme;

  /** The fme token. */
  @Value("${integration.fme.token}")
  private String fmeToken;

  /** The fme collection mapper. */
  @Autowired
  private FMECollectionMapper fmeCollectionMapper;

  /** The kafka sender utils. */
  @Autowired
  private KafkaSenderUtils kafkaSenderUtils;

  /** The rest template. */
  @Autowired
  private RestTemplate restTemplate;

  /** The user management controller zull. */
  @Autowired
  private UserManagementControllerZull userManagementControllerZull;

  /** The fme job repository. */
  @Autowired
  private FMEJobRepository fmeJobRepository;

  /** The lock service. */
  @Autowired
  private LockService lockService;

  /** The dataset metabase controller zuul. */
  @Autowired
  private DataSetMetabaseControllerZuul datasetMetabaseControllerZuul;

  /** The job controller zuul. */
  @Autowired
  private JobControllerZuul jobControllerZuul;

  /** The dataflow service. */
  @Autowired
  private DataflowService dataflowService;

  /** The fme user repository. */
  @Autowired
  private FMEUserRepository fmeUserRepository;


  /**
   * Submit async job.
   *
   * @param repository the repository
   * @param workspace the workspace
   * @param fmeAsyncJob the fme async job
   * @param dataflowId the dataflow id
   * @param jobVO the job
   * @return the integer
   */
  @Override
  public Integer submitAsyncJob(String repository, String workspace, FMEAsyncJob fmeAsyncJob,
                                Long dataflowId, JobVO jobVO) {

    String jobId = (jobVO != null) ? jobVO.getId().toString() : null;

    UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder.newInstance();

    Map<String, String> headerInfo = new HashMap<>();
    headerInfo.put(CONTENT_TYPE, APPLICATION_JSON);
    headerInfo.put(ACCEPT, APPLICATION_JSON);

    Map<String, Object> body = toV4JobBody(repository, workspace, fmeAsyncJob);

    ResponseEntity<SubmitResult> checkResult = null;
    Integer result = 0;
    try {
      HttpEntity<Map<String, Object>> request =
          createHttpRequest(body, Collections.emptyMap(), headerInfo, dataflowId);
      checkResult = this.restTemplate.exchange(uriComponentsBuilder.scheme(fmeScheme).host(fmeHost)
          .path("fmeapiv4/jobs").build().toString(), HttpMethod.POST, request,
          SubmitResult.class);

      if (null != checkResult && null != checkResult.getBody()
              && null != checkResult.getBody().getId()) { // NOSONAR check result and body are verified
        // not to be null. false positive
        LOG.info("FME called successfully: HTTP:{}", checkResult.getStatusCode());
        result = checkResult.getBody().getId(); // NOSONAR check result and body are verified not to
        // be null. false positive
      } else {
        throw new IllegalStateException("Error submitting job to FME, no result retrieved");
      }

    } catch (HttpStatusCodeException exception) {
      LOG.error("For jobId {} Status code: {} message: {}", jobId,  exception.getStatusCode().value(),
              exception.getMessage(), exception);
      Map<String, PublishedParameter> mapParameters = fmeAsyncJob.getPublishedParameters().stream()
              .collect(Collectors.toMap(PublishedParameter::getName, Function.identity()));

      updateFailedJobAndProcess(jobVO);

      Long datasetId = null;
      String fileName = "";
      if (mapParameters.containsKey("datasetId")) {
        datasetId = Long.valueOf(mapParameters.get("datasetId").getValue().toString());
      }
      if (mapParameters.containsKey("inputfile")) {
        fileName = mapParameters.get("inputfile").getValue().toString();
      }
      String user = SecurityContextHolder.getContext().getAuthentication().getName();
      NotificationVO notificationVO =
              NotificationVO.builder().user(user).error("Error calling to FME").datasetId(datasetId)
                      .dataflowId(dataflowId).fileName(fileName).build();
      try {
        kafkaSenderUtils.releaseNotificableKafkaEvent(EventType.CALL_FME_PROCESS_FAILED_EVENT, null,
                notificationVO);
      } catch (EEAException e1) {
        LOG.error("Failed sending kafka notification for jobId {} due to an error calling FME: {}", jobId,
                e1.getMessage(), e1);
      }
    }
    return result;
  }

  private void updateFailedJobAndProcess(JobVO jobVO){
    if (jobVO != null) {
      try {
        jobControllerZuul.updateJobAndProcess(jobVO.getId(), JobStatusEnum.FAILED, ProcessStatusEnum.CANCELED);
      } catch (Exception e) {
        LOG.error("Could not update failed job and process for job id {} ", jobVO.getId(), e);
      }
    }
  }

  /**
   * Builds the JSON body for FME REST API v4's POST /jobs from the existing v3-shaped
   * FMEAsyncJob (NMDirectives/Directive/PublishedParameter lists), which v4 expects flattened
   * into plain maps.
   *
   * @param repository the repository
   * @param workspace the workspace
   * @param fmeAsyncJob the fme async job
   * @return the request body
   */
  private Map<String, Object> toV4JobBody(String repository, String workspace,
      FMEAsyncJob fmeAsyncJob) {
    Map<String, Object> body = new HashMap<>();
    body.put("repository", repository);
    body.put("workspace", workspace);

    NMDirectives nmDirectives = fmeAsyncJob.getNmDirectives();
    if (null != nmDirectives) {
      body.put("successTopics", nmDirectives.getSuccessTopics());
      body.put("failureTopics", nmDirectives.getFailureTopics());
      if (null != nmDirectives.getDirectives()) {
        body.put("directives", nmDirectives.getDirectives().stream()
            .collect(Collectors.toMap(Directive::getName, Directive::getValue)));
      }
    }

    if (null != fmeAsyncJob.getPublishedParameters()) {
      body.put("publishedParameters", fmeAsyncJob.getPublishedParameters().stream()
          .collect(Collectors.toMap(PublishedParameter::getName, PublishedParameter::getValue)));
    }

    return body;
  }

  /**
   * Send file.
   *
   * @param idDataset the id dataset
   * @param idProvider the id provider
   * @param fileName the file name
   * @return the file submit result
   */
  @Override
  public FileSubmitResult sendFile(Long idDataset, String idProvider, String fileName) {

    String path = idDataset + "/" + (null != idProvider ? idProvider : "design");

    UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder.newInstance();
    Map<String, String> headerInfo = new HashMap<>();
    File file = new File(fileName);

    try {
      if (StringUtils.isNotBlank(file.getName())) {
        headerInfo.put("Content-Disposition",
                "attachment; filename*=UTF-8''\"" + URLEncoder.encode(file.getName(), "UTF-8") + "\"");
      }
    } catch (UnsupportedEncodingException e) {
      LOG.error("Error encoding file: {}", file.getName());
    }

    headerInfo.put(CONTENT_TYPE, "application/octet-stream");
    headerInfo.put(ACCEPT, APPLICATION_JSON);
    DataSetMetabaseVO dataset = datasetMetabaseControllerZuul.findDatasetMetabaseById(idDataset);

    DataFlowVO dataflowVO = null;
    String token = fmeToken;
    FileSubmitResult result = new FileSubmitResult();
    try {
      /* //FME Basic auth replacement with token
      if (null != dataset.getDataflowId()) {
        dataflowVO = dataflowService.getMetabaseById(dataset.getDataflowId());

        if (null != dataflowVO && null != dataflowVO.getFmeUserId()) {
          FMEUser fmeUser = fmeUserRepository.findById(dataflowVO.getFmeUserId()).orElse(null);
          if (null != fmeUser) {
            String userPass = fmeUser.getUsername() + ":" + fmeUser.getPassword();
            token = "Basic " + Base64.getEncoder().encodeToString(userPass.getBytes());
          }
        }
      }*/
      String result2 = "";
      // NOTE: query-param shape here (path/overwrite/createDirectories) is not
      // live-verified against the v4 schema - unlike directory/download (both
      // confirmed to be JSON-body, not query-param, once checked against the real
      // schema), this one hasn't been checked the same way. createDirectories in
      // particular is unconfirmed to exist in v4 at all. Verify before relying on
      // this in production.
      String url = uriComponentsBuilder.scheme(fmeScheme).host(fmeHost)
          .path("fmeapiv4/resources/connections/Reportnet3/upload")
          .queryParam("path", path).queryParam("overwrite", true)
          .queryParam("createDirectories", true).build().toString();
      MultiValueMap<String, Object> bodyMap = new LinkedMultiValueMap<>();
      bodyMap.add("files", new FileSystemResource(file));
      HttpHeaders headers = new HttpHeaders();
      headers.setContentType(MediaType.MULTIPART_FORM_DATA);
      headers.add(ACCEPT, APPLICATION_JSON);
      String boundary = Long.toHexString(System.currentTimeMillis());
      headers.add(CONTENT_TYPE, "multipart/form-data; boundary=" + boundary);
      headers.add("Host", "fme.discomap.eea.europa.eu");
      headers.add("Authorization", token);
      headers.add("Connection", "keep-alive");
      HttpEntity<MultiValueMap<String, Object>> requestEntity = new HttpEntity<>(bodyMap, headers);
      SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
      requestFactory.setBufferRequestBody(false);
      requestFactory.setConnectTimeout(7200000);
      requestFactory.setReadTimeout(7200000);
      RestTemplate restTemplate = new RestTemplate();
      restTemplate.setRequestFactory(requestFactory);
      ResponseEntity<String> checkResult =
              restTemplate.exchange(url, HttpMethod.POST, requestEntity, String.class);

      if (null != checkResult && null != checkResult.getBody()) {
        if (checkResult.getBody() != null) {
          result2 = checkResult.getBody().replace("[", "").replace("]", "");
          ObjectMapper mapper = new ObjectMapper();
          try {
            result = mapper.readValue(result2, FileSubmitResult.class);
            LOG.info("File send to FME succesfully with result {}", result);
          } catch (JsonProcessingException e) {
            e.printStackTrace();
          }
        }
      }
    } catch (ResourceAccessException e) {
      LOG.error("Error getting the file to send it to FME. File {}, datasetId {}",
              file.getName(), dataset.getId(), e);
    }
    return result;
  }

  /**
   * Creates the directory.
   *
   * @param idDataset the id dataset
   * @param idProvider the id provider
   *
   * @return the http status
   */
  @Override
  public HttpStatus createDirectory(Long idDataset, String idProvider) {

    String path = idDataset + "/" + (null != idProvider ? idProvider : "design");

    UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder.newInstance();
    Map<String, String> headerInfo = new HashMap<>();
    headerInfo.put(CONTENT_TYPE, APPLICATION_JSON);
    headerInfo.put(ACCEPT, APPLICATION_JSON);

    Map<String, String> body = new HashMap<>();
    body.put("directoryName", "ExportFiles");
    body.put("path", path);

    DataSetMetabaseVO dataset = datasetMetabaseControllerZuul.findDatasetMetabaseById(idDataset);
    HttpEntity<Map<String, String>> request =
        createHttpRequest(body, Collections.emptyMap(), headerInfo, dataset.getDataflowId());
    String url = uriComponentsBuilder.scheme(fmeScheme).host(fmeHost)
        .path("fmeapiv4/resources/connections/Reportnet3/directory").build().toString();

    ResponseEntity<FileSubmitResult> checkResult = null;
    try {
      checkResult =
              this.restTemplate.exchange(url, HttpMethod.POST, request, FileSubmitResult.class);
    } catch (HttpClientErrorException e) {
      LOG.info("FME called successfully but directory already exist. datasetId {}, providerId {}", idDataset, idProvider);
      return e.getStatusCode();
    }
    LOG.info("Created directory. datasetId {}, providerId {}", idDataset, idProvider);
    return checkResult.getStatusCode();

  }


  /**
   * Receive file.
   *
   * <p>v4 download is POST + JSON body {"path":..., "disposition":...}, not v3's
   * GET + query params - confirmed from the live v4 API schema.</p>
   *
   * @param idDataset the id dataset
   * @param providerId the provider id
   * @param fileName the file name
   *
   * @return the file submit result
   */
  @Override
  public InputStream receiveFile(Long idDataset, Long providerId, String fileName) {

    String path = idDataset + "/" + (null != providerId ? providerId : "design")
        + "/ExportFiles/" + fileName;

    Map<String, Object> body = new HashMap<>();
    body.put("path", path);
    body.put("disposition", "attachment");

    UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder.newInstance();
    Map<String, String> headerInfo = new HashMap<>();
    headerInfo.put(CONTENT_TYPE, APPLICATION_JSON);
    headerInfo.put(ACCEPT, "application/octet-stream");

    DataSetMetabaseVO dataset = datasetMetabaseControllerZuul.findDatasetMetabaseById(idDataset);
    HttpEntity<Map<String, Object>> request =
        createHttpRequest(body, Collections.emptyMap(), headerInfo, dataset.getDataflowId());

    ResponseEntity<byte[]> checkResult = null;
    try {
      checkResult = this.restTemplate.exchange(uriComponentsBuilder.scheme(fmeScheme).host(fmeHost)
          .path("fmeapiv4/resources/connections/Reportnet3/download").build().toString(),
          HttpMethod.POST, request, byte[].class);
    } catch (HttpClientErrorException e) {
      LOG.error("Error downloading file: {}  from FME for datasetId {}", fileName, idDataset, e);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error downloading file: {} from FME. Message: {}", fileName, e.getMessage());
      throw e;
    }
    InputStream stream = null;
    if (null != checkResult && null != checkResult.getBody()) {
      stream = new ByteArrayInputStream(checkResult.getBody()); // NOSONAR check result and body are
      // verified not to be null. false
      // positive
    } else {
      stream = new ByteArrayInputStream(new byte[0]);
    }
    return stream;
  }


  /**
   * Find repository.
   *
   * @param datasetId the dataset id
   * @return the FME collection VO
   */
  @Override
  public FMECollectionVO findRepository(Long datasetId) {

    Map<String, String> uriParams = new HashMap<>();
    uriParams.put("limit", String.valueOf(-1));
    uriParams.put("offset", String.valueOf(-1));
    Map<String, String> headerInfo = new HashMap<>();
    headerInfo.put(ACCEPT, APPLICATION_JSON);

    UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder.newInstance();
    DataSetMetabaseVO dataset = datasetMetabaseControllerZuul.findDatasetMetabaseById(datasetId);
    HttpEntity<Void> request =
            createHttpRequest(null, uriParams, headerInfo, dataset.getDataflowId());

    ResponseEntity<FMECollection> responseEntity =
        this.restTemplate.exchange(
            uriComponentsBuilder.scheme(fmeScheme).host(fmeHost).path("fmeapiv4/repositories")
                .buildAndExpand(uriParams).toString(),
            HttpMethod.GET, request, FMECollection.class);

    FMECollection result =
            Optional.ofNullable(responseEntity).map(ResponseEntity::getBody).orElse(null);

    return fmeCollectionMapper.entityToClass(result);
  }


  /**
   * Find items.
   *
   * @param repository the repository
   * @param datasetId the dataset id
   * @return the FME collection VO
   */
  @Override
  public FMECollectionVO findItems(String repository, Long datasetId) {
    if (!isValidRepositoryName(repository)) {
      LOG.warn("Invalid FME repository name for datasetId {}", datasetId);
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid FME repository name");
    }

    Map<String, String> uriParams = new HashMap<>();
    uriParams.put("type", "workspace");
    Map<String, String> headerInfo = new HashMap<>();
    headerInfo.put(ACCEPT, APPLICATION_JSON);

    UriComponentsBuilder uriComponentsBuilder = UriComponentsBuilder.newInstance();
    DataSetMetabaseVO dataset = datasetMetabaseControllerZuul.findDatasetMetabaseById(datasetId);
    HttpEntity<Void> request =
            createHttpRequest(null, uriParams, headerInfo, dataset.getDataflowId());

    // The repository name is encoded as one path segment; a URI is passed so RestTemplate does not
    // encode it again
    ResponseEntity<FMECollection> responseEntity = this.restTemplate.exchange(uriComponentsBuilder
        .scheme(fmeScheme).host(fmeHost)
        .pathSegment("fmeapiv4", "repositories", repository, "items").build().encode().toUri(),
        HttpMethod.GET, request, FMECollection.class);

    FMECollection result =
            Optional.ofNullable(responseEntity).map(ResponseEntity::getBody).orElse(null);

    return fmeCollectionMapper.entityToClass(result);

  }

  /**
   * Checks that the repository name can be used as one part of the FME address: not blank and made
   * only of the allowed characters.
   *
   * @param repository the repository
   *
   * @return true, if the name can be used in the FME address
   */
  private static boolean isValidRepositoryName(String repository) {
    return StringUtils.isNotBlank(repository)
        && REPOSITORY_NAME_PATTERN.matcher(repository).matches();
  }

  /**
   * Authenticate and authorize.
   *
   * @param apiKey the api key
   * @param rn3JobId the rn 3 job id
   *
   * @return the FME job
   *
   * @throws EEAForbiddenException the EEA forbidden exception
   * @throws EEAUnauthorizedException the EEA unauthorized exception
   */
  @Override
  public FMEJob authenticateAndAuthorize(String apiKey, Long rn3JobId)
          throws EEAForbiddenException, EEAUnauthorizedException {

    TokenVO tokenVO;
    if (null != apiKey && !apiKey.isEmpty()
            && null != (tokenVO = userManagementControllerZull.authenticateUserByApiKey(apiKey))) {

      // Authentication
      String userName = tokenVO.getPreferredUsername();
      Set<String> roles = tokenVO.getRoles();
      Set<String> groups = tokenVO.getGroups();
      if (null != groups && !groups.isEmpty()) {
        groups.stream().map(group -> {
          if (group.startsWith("/")) {
            group = group.substring(1);
          }
          return group.toUpperCase();
        }).forEach(roles::add);
      }
      UserDetails userDetails = EeaUserDetails.create(userName, roles);
      UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
              userDetails, "ApiKey " + apiKey, userDetails.getAuthorities());
      Map<String, String> details = new HashMap<>();
      details.put(AuthenticationDetails.USER_ID, tokenVO.getUserId());
      authentication.setDetails(details);
      SecurityContextHolder.getContext().setAuthentication(authentication);

      // Authorization
      FMEJob fmeJob = fmeJobRepository.findById(rn3JobId).orElse(null);
      if (!(null != fmeJob && userName.equals(fmeJob.getUserName()))) {
        LOG.error("User not allowed: userName={}, fmeJobId={}", userName, rn3JobId);
        throw new EEAForbiddenException(EEAErrorMessage.FORBIDDEN);
      }

      LOG.info("Successfully logged in: userName={}, apiKey={}, fmeJob={}", userName, apiKey,
              fmeJob);
      return fmeJob;
    }
    LOG.error("Invalid apiKey: {}", apiKey);
    throw new EEAUnauthorizedException(EEAErrorMessage.UNAUTHORIZED);
  }

  /**
   * Release notifications.
   *
   * @param fmeJob the fme job
   * @param statusNumber the status number
   * @param notificationRequired the notification required
   */
  @Override
  public void releaseNotifications(FMEJob fmeJob, long statusNumber, boolean notificationRequired) {

    // Build the major notification
    EventType eventType = null;
    boolean isReporting = null != fmeJob.getProviderId();
    boolean isStatusCompleted = statusNumber == 0L;
    NotificationVO notificationVO = NotificationVO.builder().user(fmeJob.getUserName())
            .datasetId(fmeJob.getDatasetId()).dataflowId(fmeJob.getDataflowId())
            .fileName(fmeJob.getFileName()).providerId(fmeJob.getProviderId()).build();
    // Set the notification EventType
    switch (fmeJob.getOperation()) {
      case IMPORT:
        eventType = importNotification(isReporting, isStatusCompleted, fmeJob.getDatasetId(),
                fmeJob.getUserName(), notificationRequired);
        break;
      case EXPORT:
        eventType = exportNotification(isReporting, isStatusCompleted);
        break;
      case EXPORT_EU_DATASET:
        eventType = exportEUDatasetNotification(isStatusCompleted);
        break;
      case IMPORT_FROM_OTHER_SYSTEM:
        eventType = importFromOtherSystemNotification(isReporting, isStatusCompleted,
                fmeJob.getDatasetId(), fmeJob.getUserName());
        break;
      default:
        throw new UnsupportedOperationException("Not yet implemented");
    }

    // Release the notification
    try {
      if (null != eventType) {
        notificationVO.setDatasetName(datasetMetabaseControllerZuul
                .findDatasetMetabaseById(fmeJob.getDatasetId()).getDataSetName());
        notificationVO
                .setDataflowName(dataflowService.getMetabaseById(fmeJob.getDataflowId()).getName());

        kafkaSenderUtils.releaseNotificableKafkaEvent(eventType, null, notificationVO);
      }
    } catch (EEAException e) {
      LOG.error("Error realeasing event: FMEJob={}", fmeJob, e);
    }
    catch (Exception e) {
      LOG.error("Unexpected error! Error releasing event: FMEJob={} Message: {}", fmeJob, e.getMessage());
      throw e;
    }
  }

  /**
   * Update job status.
   *
   * @param fmeJob the fme job
   * @param statusNumber the status number
   */
  @Override
  @Transactional
  public void updateJobStatus(FMEJob fmeJob, long statusNumber) {
    fmeJob.setStatus(statusNumber == 0L ? FMEJobstatus.SUCCESS : FMEJobstatus.FAILURE);
    fmeJobRepository.save(fmeJob);
  }


  /**
   * Creates the http request.
   *
   * @param <T> the generic type
   * @param body the body
   * @param uriParams the uri params
   * @param headerInfo the header info
   * @param dataflowId the dataflow id
   * @return the http entity
   */
  private <T> HttpEntity<T> createHttpRequest(T body, Map<String, String> uriParams,
                                              Map<String, String> headerInfo, Long dataflowId) {
    DataFlowVO dataflowVO = null;
    String token = fmeToken;
    /* //FME Basic auth replacement with token
    if (null != dataflowId) {
      try {
        dataflowVO = dataflowService.getMetabaseById(dataflowId);
      } catch (EEAException e) {
      }
      if (null != dataflowVO && null != dataflowVO.getFmeUserId()) {
        FMEUser fmeUser = fmeUserRepository.findById(dataflowVO.getFmeUserId()).orElse(null);
        if (null != fmeUser) {
          String userPass = fmeUser.getUsername() + ":" + fmeUser.getPassword();
          token = "Basic " + Base64.getEncoder().encodeToString(userPass.getBytes());
        }
      }
    }
    */
    headerInfo.put(LiteralConstants.AUTHORIZATION_HEADER, token);
    HttpHeaders headers = createBasicHeaders(headerInfo);
    return new HttpEntity<>(body, headers);
  }

  /**
   * Creates the basic headers.
   *
   * @param headersInfo the headers info
   *
   * @return the http headers
   */
  private HttpHeaders createBasicHeaders(Map<String, String> headersInfo) {
    HttpHeaders headers = new HttpHeaders();
    headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));

    if (null != headersInfo && headersInfo.size() > 0) {
      headersInfo.entrySet().forEach(entry -> headers.set(entry.getKey(), entry.getValue()));
    }
    return headers;
  }

  /**
   * Import notification.
   *
   * @param isReporting the is reporting
   * @param isStatusCompleted the is status completed
   * @param datasetId the dataset id
   * @param userName the user name
   * @param notificationRequired the notification required
   *
   * @return the event type
   */
  private EventType importNotification(boolean isReporting, boolean isStatusCompleted,
                                       Long datasetId, String userName, boolean notificationRequired) {

    EventType eventType = null;
    // Release lock related to Releasing Process
    releaseLockReleasingProcess(datasetId);
    if (isStatusCompleted) {
      if (notificationRequired) {
        if (isReporting) {
          eventType = EventType.EXTERNAL_IMPORT_REPORTING_COMPLETED_EVENT;
        } else {
          eventType = EventType.EXTERNAL_IMPORT_DESIGN_COMPLETED_EVENT;
        }
      }
    } else {
      if (isReporting) {
        eventType = EventType.EXTERNAL_IMPORT_REPORTING_FAILED_EVENT;
      } else {
        eventType = EventType.EXTERNAL_IMPORT_DESIGN_FAILED_EVENT;
      }
    }

    Map<String, Object> importFileData = new HashMap<>();
    importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_FILE_DATA.getValue());
    importFileData.put(LiteralConstants.DATASETID, datasetId);
    lockService.removeLockByCriteria(importFileData);
    Map<String, Object> importBigFileData = new HashMap<>();
    importFileData.put(LiteralConstants.SIGNATURE, LockSignature.IMPORT_BIG_FILE_DATA.getValue());
    importFileData.put(LiteralConstants.DATASETID, datasetId);
    lockService.removeLockByCriteria(importBigFileData);

    return eventType;
  }

  /**
   * Export notification.
   *
   * @param isReporting the is provider
   * @param isStatusCompleted the is status completed
   *
   * @return the event type
   */
  private EventType exportNotification(boolean isReporting, boolean isStatusCompleted) {
    EventType eventType;
    if (isStatusCompleted) {
      if (isReporting) {
        eventType = EventType.EXTERNAL_EXPORT_REPORTING_COMPLETED_EVENT;
      } else {
        eventType = EventType.EXTERNAL_EXPORT_DESIGN_COMPLETED_EVENT;
      }
    } else {
      if (isReporting) {
        eventType = EventType.EXTERNAL_EXPORT_REPORTING_FAILED_EVENT;
      } else {
        eventType = EventType.EXTERNAL_EXPORT_DESIGN_FAILED_EVENT;
      }
    }
    return eventType;
  }

  /**
   * Export EU dataset notification.
   *
   * @param isStatusCompleted the is status completed
   *
   * @return the event type
   */
  private EventType exportEUDatasetNotification(boolean isStatusCompleted) {
    EventType eventType;
    if (isStatusCompleted) {
      eventType = EventType.EXTERNAL_EXPORT_EUDATASET_COMPLETED_EVENT;
    } else {
      eventType = EventType.EXTERNAL_EXPORT_EUDATASET_FAILED_EVENT;
    }
    return eventType;
  }


  /**
   * Import from other system notification.
   *
   * @param isReporting the is reporting
   * @param isStatusCompleted the is status completed
   * @param datasetId the dataset id
   * @param userName the user name
   *
   * @return the event type
   */
  private EventType importFromOtherSystemNotification(boolean isReporting,
                                                      boolean isStatusCompleted, Long datasetId, String userName) {
    EventType eventType;
    // Release lock related to Releasing Process
    releaseLockReleasingProcess(datasetId);
    if (isStatusCompleted) {
      if (isReporting) {
        eventType = EventType.EXTERNAL_IMPORT_REPORTING_FROM_OTHER_SYSTEM_COMPLETED_EVENT;
      } else {
        eventType = EventType.EXTERNAL_IMPORT_DESIGN_FROM_OTHER_SYSTEM_COMPLETED_EVENT;
      }
    } else {
      if (isReporting) {
        eventType = EventType.EXTERNAL_IMPORT_REPORTING_FROM_OTHER_SYSTEM_FAILED_EVENT;
      } else {
        eventType = EventType.EXTERNAL_IMPORT_DESIGN_FROM_OTHER_SYSTEM_FAILED_EVENT;
      }
    }
    return eventType;
  }


  /**
   * Release lock releasing process.
   *
   * @param datasetId the dataset id
   */
  private void releaseLockReleasingProcess(Long datasetId) {
    // Release lock to the releasing process
    DataSetMetabaseVO datasetMetabaseVO =
            datasetMetabaseControllerZuul.findDatasetMetabaseById(datasetId);
    if (datasetMetabaseVO.getDataProviderId() != null) {
      Map<String, Object> releaseSnapshots = new HashMap<>();
      releaseSnapshots.put(LiteralConstants.SIGNATURE, LockSignature.RELEASE_SNAPSHOTS.getValue());
      releaseSnapshots.put(LiteralConstants.DATAFLOWID, datasetMetabaseVO.getDataflowId());
      releaseSnapshots.put(LiteralConstants.DATAPROVIDERID, datasetMetabaseVO.getDataProviderId());
      lockService.removeLockByCriteria(releaseSnapshots);
    }
  }

  /**
   * Update job status by id.
   *
   * @param jobId the job id
   * @param status the status
   */
  @Override
  @Transactional
  public void updateJobStatusById(Long jobId, Long status) {
    FMEJob fmeJob = fmeJobRepository.findById(jobId).orElse(null);
    if (null != fmeJob) {
      updateJobStatus(fmeJob, status);
    }
  }
}
