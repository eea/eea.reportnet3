package org.eea.dataflow.service.impl;

import java.io.IOException;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.transaction.Transactional;
import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.eea.dataflow.mapper.DataProviderGroupMapper;
import org.eea.dataflow.mapper.DataProviderMapper;
import org.eea.dataflow.mapper.FMEUserMapper;
import org.eea.dataflow.mapper.LeadReporterMapper;
import org.eea.dataflow.mapper.RepresentativeMapper;
import org.eea.dataflow.persistence.domain.DataProvider;
import org.eea.dataflow.persistence.domain.DataProviderGroup;
import org.eea.dataflow.persistence.domain.Dataflow;
import org.eea.dataflow.persistence.domain.LeadReporter;
import org.eea.dataflow.persistence.domain.Representative;
import org.eea.dataflow.persistence.repository.DataProviderGroupRepository;
import org.eea.dataflow.persistence.repository.DataProviderRepository;
import org.eea.dataflow.persistence.repository.DataflowRepository;
import org.eea.dataflow.persistence.repository.FMEUserRepository;
import org.eea.dataflow.persistence.repository.LeadReporterRepository;
import org.eea.dataflow.persistence.repository.RepresentativeRepository;
import org.eea.dataflow.service.RepresentativeService;
import org.eea.exception.EEAErrorMessage;
import org.eea.exception.EEAException;
import org.eea.interfaces.controller.dataset.DatasetController;
import org.eea.interfaces.controller.dataset.DatasetController.DataSetControllerZuul;
import org.eea.interfaces.controller.dataset.DatasetMetabaseController.DataSetMetabaseControllerZuul;
import org.eea.interfaces.controller.dataset.ReferenceDatasetController.ReferenceDatasetControllerZuul;
import org.eea.interfaces.controller.ums.UserManagementController.UserManagementControllerZull;
import org.eea.interfaces.vo.dataflow.*;
import org.eea.interfaces.vo.dataflow.enums.TypeDataProviderEnum;
import org.eea.interfaces.vo.dataflow.enums.TypeDataflowEnum;
import org.eea.interfaces.vo.dataflow.enums.TypeStatusEnum;
import org.eea.interfaces.vo.dataset.ReferenceDatasetVO;
import org.eea.interfaces.vo.dataset.ReportingDatasetVO;
import org.eea.interfaces.vo.ums.ResourceAccessVO;
import org.eea.interfaces.vo.ums.ResourceAssignationVO;
import org.eea.interfaces.vo.ums.UserRepresentationVO;
import org.eea.interfaces.vo.ums.enums.ResourceGroupEnum;
import org.eea.interfaces.vo.ums.enums.ResourceTypeEnum;
import org.eea.interfaces.vo.ums.enums.SecurityRoleEnum;
import org.eea.kafka.domain.EventType;
import org.eea.kafka.domain.NotificationVO;
import org.eea.kafka.utils.KafkaSenderUtils;
import org.eea.security.authorization.ObjectAccessRoleEnum;
import org.eea.security.jwt.expression.EeaSecurityExpressionRoot;
import org.eea.security.jwt.utils.EntityAccessService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Async;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import com.opencsv.CSVWriter;
import io.jsonwebtoken.lang.Collections;
import org.springframework.web.server.ResponseStatusException;

/** The Class RepresentativeServiceImpl. */
@Service("dataflowRepresentativeService")
public class RepresentativeServiceImpl implements RepresentativeService {

  /** The Constant REGEX: {@value}. */
  private static final String REGEX = "-";

  /** The Constant EMAIL_REGEX: {@value}. */
  private static final String EMAIL_REGEX =
      "^[a-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\\.[a-z0-9!#$%&'*+/=?^_`{|}~-]+)*@(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z0-9](?:[a-z0-9-]*[a-z0-9])?$"; // NOSONAR

  /** The Constant ROLE_PROVIDER: {@value}. */
  private static final String ROLE_PROVIDER = "ROLE_PROVIDER-";

  /** The representative repository. */
  @Autowired
  private RepresentativeRepository representativeRepository;

  /** The data provider repository. */
  @Autowired
  private DataProviderRepository dataProviderRepository;

  @Autowired
  private DataSetControllerZuul dataSetControllerZuul;

  /** The data provider repository. */
  @Autowired
  private DataProviderGroupRepository dataProviderGroupRepository;

  /** The dataflow repository. */
  @Autowired
  private DataflowRepository dataflowRepository;

  /** The representative mapper. */
  @Autowired
  private RepresentativeMapper representativeMapper;

  /** The data provider mapper. */
  @Autowired
  private DataProviderMapper dataProviderMapper;

  /** The lead reporter mapper. */
  @Autowired
  private LeadReporterMapper leadReporterMapper;

  /** The data provider group mapper. */
  @Autowired
  private DataProviderGroupMapper dataProviderGroupMapper;

  /** The user management controller zull. */
  @Autowired
  private UserManagementControllerZull userManagementControllerZull;

  /** The lead reporter repository. */
  @Autowired
  private LeadReporterRepository leadReporterRepository;

  /** The dataset metabase controller. */
  @Autowired
  private DataSetMetabaseControllerZuul datasetMetabaseController;

  /** The reference dataset controller zuul. */
  @Autowired
  private ReferenceDatasetControllerZuul referenceDatasetControllerZuul;

  /** The entity access service. */
  @Autowired
  private EntityAccessService entityAccessService;

  /** The FME user repository. */
  @Autowired
  private FMEUserRepository fmeUserRepository;

  /** The FME user mapper. */
  @Autowired
  private FMEUserMapper fmeUserMapper;

  /** The kafka sender utils. */
  @Autowired
  private KafkaSenderUtils kafkaSenderUtils;

  /**
   * The delimiter.
   */
  @Value("${exportDataDelimiter}")
  private char delimiter;


  /** The Constant LOG. */
  private static final Logger LOG = LoggerFactory.getLogger(RepresentativeServiceImpl.class);

  /** The Constant EMAIL: {@value}. */
  private static final String EMAIL = "Email";

  /** The Constant REPRESENTING: {@value}. */
  private static final String REPRESENTING = "Representing";

  /** The Constant IMPORTED: {@value}. */
  private static final String IMPORTED = "Imported";

  /** The Constant OK_IMPORT: {@value}. */
  private static final String OK_IMPORT = "OK - imported";

  /** The Constant KO_INVALID_EMAIL: {@value}. */
  private static final String KO_INVALID_EMAIL = "KO - invalid email";

  /** The Constant KO_ALREADY_EXISTS: {@value}. */
  private static final String KO_ALREADY_EXISTS =
      "KO - imported user already exists in Reportnet representing for the same Representative.";

  /** The Constant KO_REPRESENTATIVE_ALREADY_EXISTS: {@value}. */
  private static final String KO_REPRESENTATIVE_ALREADY_EXISTS =
      "KO - imported Representative already exists";

  /**
   * Creates the representative.
   *
   * @param dataflowId the dataflow id
   * @param representativeVO the representative VO
   * @return the long
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public Long createRepresentative(Long dataflowId, RepresentativeVO representativeVO)
      throws EEAException {

    Long dataProviderId = representativeVO.getDataProviderId();
    Dataflow dataflow = dataflowRepository.findById(dataflowId).orElse(null);

    if (dataflow == null) {
      throw new EEAException(EEAErrorMessage.DATAFLOW_NOTFOUND);
    }

    Representative repre =
        representativeRepository.findOneByDataflow_IdAndDataProvider_Id(dataflowId, dataProviderId);
    if (repre != null) {
      throw new EEAException(EEAErrorMessage.REPRESENTATIVE_DUPLICATED);
    }

    DataProvider dataProvider = new DataProvider();
    dataProvider.setId(dataProviderId);
    Representative representative = representativeMapper.classToEntity(representativeVO);
    representative.setDataflow(dataflow);
    representative.setDataProvider(dataProvider);
    representative.setReceiptDownloaded(false);
    representative.setReceiptOutdated(false);
    representative.setHasDatasets(false);
    representative.setId(0L);
    representative.setLeadReporters(new ArrayList<>());

    LOG.info("Inserted new representative relation to dataflow: {}", dataflowId);
    return representativeRepository.save(representative).getId();
  }

  /**
   * Delete dataflow representative.
   *
   * @param dataflowRepresentativeId the dataflow representative id
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void deleteDataflowRepresentative(Long dataflowRepresentativeId) throws EEAException {
    if (dataflowRepresentativeId == null) {
      throw new EEAException(EEAErrorMessage.DATAFLOW_NOTFOUND);
    }
    representativeRepository.deleteById(dataflowRepresentativeId);
  }

  /**
   * Delete dataflow representatives.
   *
   * @param dataflowId the dataflow id
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void deleteDataflowRepresentatives(Long dataflowId) throws EEAException {
    if (dataflowId == null) {
      throw new EEAException(EEAErrorMessage.DATAFLOW_NOTFOUND);
    }
    Dataflow dataflow = dataflowRepository.findById(dataflowId).
            orElseThrow(() -> new EEAException(EEAErrorMessage.DATAFLOW_NOTFOUND));
    if (dataflow.getStatus() != TypeStatusEnum.DESIGN) {
        throw new EEAException(EEAErrorMessage.NOT_DESIGN_DATAFLOW);
    }
    representativeRepository.deleteByDataflowId(dataflowId);
  }

  /**
   * Update dataflow representative.
   *
   * @param representativeVO the representative VO
   * @return the long
   */
  @Override
  @Transactional
  public Long updateDataflowRepresentative(RepresentativeVO representativeVO) {

    // load old relationship
    Representative representative =
        representativeRepository.findById(representativeVO.getId()).orElse(new Representative());

    if (representativeVO.getDataProviderId() != null) {
      DataProvider dataProvider = new DataProvider();
      dataProvider.setId(representativeVO.getDataProviderId());
      representative.setDataProvider(dataProvider);
    }
    if (representativeVO.getReceiptDownloaded() != null) {
      representative.setReceiptDownloaded(representativeVO.getReceiptDownloaded());
    }
    if (representativeVO.getReceiptOutdated() != null) {
      representative.setReceiptOutdated(representativeVO.getReceiptOutdated());
    }

    // save changes
    return representativeRepository.save(representative).getId();
  }

  /**
   * Update the receipt flags of an existing representative. Nothing else is changed.
   *
   * @param representativeVO the representative VO
   * @return the representative id
   * @throws EEAException if the representative does not exist
   */
  @Override
  @Transactional
  public Long updateRepresentativeReceipt(RepresentativeVO representativeVO)
      throws EEAException {
    Representative representative = null == representativeVO.getId() ? null
        : representativeRepository.findById(representativeVO.getId()).orElse(null);
    if (null == representative) {
      throw new EEAException(EEAErrorMessage.REPRESENTATIVE_NOT_FOUND);
    }
    if (representativeVO.getReceiptDownloaded() != null) {
      representative.setReceiptDownloaded(representativeVO.getReceiptDownloaded());
    }
    if (representativeVO.getReceiptOutdated() != null) {
      representative.setReceiptOutdated(representativeVO.getReceiptOutdated());
    }
    return representativeRepository.save(representative).getId();
  }

  /**
   * Gets the all data provider types.
   *
   * @param providerType the provider type
   * @return the all data provider types
   */
  @Override
  public List<DataProviderCodeVO> getDataProviderGroupByType(TypeDataProviderEnum providerType) {
    LOG.info("obtaining the distinct representative types");
    List<DataProviderGroup> dataProviderGroups =
        dataProviderGroupRepository.findDistinctCode(providerType);

    return dataProviderGroupMapper.entityListToClass(dataProviderGroups);
  }

  /**
   * Gets the represetatives by id data flow.
   *
   * @param dataflowId the dataflow id
   * @return the represetatives by id data flow
   * @throws EEAException the EEA exception
   */
  @Override
  public List<RepresentativeVO> getRepresetativesByIdDataFlow(Long dataflowId) throws EEAException {
    if (dataflowId == null) {
      throw new EEAException(EEAErrorMessage.DATAFLOW_NOTFOUND);
    }
    LOG.info("Obtaining the representatives for the dataflow : {}", dataflowId);
    return representativeMapper
        .entityListToClass(representativeRepository.findAllByDataflow_Id(dataflowId));
  }

  /**
   * Gets the represetatives by id data flow and country code.
   *
   * @param dataflowId the dataflow id
   * @return the represetatives by id data flow
   * @throws EEAException the EEA exception
   */
  @Override
  public List<RepresentativeVO> getRepresetativesByIdDataFlowAndCountryCode(Long dataflowId, String countryCode) throws EEAException {
    if (dataflowId == null) {
      throw new EEAException(EEAErrorMessage.DATAFLOW_NOTFOUND);
    }
    LOG.info("Obtaining the representatives for the dataflow: {}, country code: {}", dataflowId, countryCode);
    return representativeMapper
        .entityListToClass(representativeRepository.findAllByDataflowIdAndCountryCode(dataflowId, countryCode));
  }

  /**
   * Find all data providers
   * @param asc
   * @param sortedColumn
   * @param providerCode
   * @param groupId
   * @param label
   * @return the data providers vo object
   */
  @Override
  public List<DataProviderCodeVO> getAllDataProviderGroups() {

    List<DataProviderGroup> providerGroupsPaginated = dataProviderGroupRepository.findAll();
    return dataProviderGroupMapper.entityListToClass(providerGroupsPaginated);
  }

  /**
   * Find all data providers
   * @param asc
   * @param sortedColumn
   * @param providerCode
   * @param groupId
   * @param label
   * @return the data providers vo object
   */
  @Override
  public DataProvidersVO getAllDataProviders(Pageable pageable, boolean asc, String sortedColumn, String providerCode, Integer groupId, String label) {

    List<DataProvider> providersPaginated = dataProviderRepository.findProvidersPaginated(pageable, asc, sortedColumn, providerCode, groupId, label);
    List<DataProviderVO> providersVOPaginated = dataProviderMapper.entityListToClass(providersPaginated);
    DataProvidersVO dataProvidersVO = new DataProvidersVO();
    dataProvidersVO.setTotalRecords(dataProviderRepository.count());
    dataProvidersVO.setFilteredRecords(dataProviderRepository.countProvidersPaginated(asc, sortedColumn, providerCode, groupId, label));
    dataProvidersVO.setProvidersList(providersVOPaginated);
    return dataProvidersVO;
  }

  /**
   * Gets the all data provider by group id.
   *
   * @param groupId the group id
   * @return the all data provider by group id
   */
  @Override
  public List<DataProviderVO> getAllDataProviderByGroupId(Long groupId) {
    return dataProviderMapper
        .entityListToClass(dataProviderRepository.findAllByDataProviderGroup_id(groupId));
  }

  /**
   * Gets the data provider by id.
   *
   * @param dataProviderId the data provider id
   * @return the data provider by id
   */
  @Override
  public DataProviderVO getDataProviderById(Long dataProviderId) {
    DataProvider dataprovider =
        dataProviderRepository.findById(dataProviderId).orElse(new DataProvider());

    return dataProviderMapper.entityToClass(dataprovider);

  }

  /**
   * Find data providers by ids.
   *
   * @param dataProviderIds the data provider ids
   * @return the list
   */
  @Override
  public List<DataProviderVO> findDataProvidersByIds(List<Long> dataProviderIds) {
    List<DataProviderVO> list = new ArrayList<>();
    Iterable<DataProvider> dataProviders = dataProviderRepository.findAllById(dataProviderIds);
    dataProviders.forEach(dataProvider -> list.add(dataProviderMapper.entityToClass(dataProvider)));
    return list;
  }

  /**
   * Find data providers by ids.
   *
   * @param code the code
   * @return the list
   */
  @Override
  public List<DataProviderVO> findDataProvidersByCode(String code) {
    List<DataProviderVO> list = new ArrayList<>();

    try {
      List<DataProvider> dataProviders = dataProviderRepository.findByCode(code);
      list = dataProviderMapper.entityListToClass(dataProviders);
    } catch (Exception e) {
      LOG.error("Unexpected error! Could not find Data Providers by code.", e);
    }

    return list;
  }

  /**
   * Gets the represetatives by dataflow id and email.
   *
   * @param dataflowId the dataflow id
   * @param email the email
   * @return the represetatives by dataflow id and email
   */
  @Override
  public List<RepresentativeVO> getRepresetativesByDataflowIdAndEmail(Long dataflowId,
      String email) {
    return representativeMapper
        .entityListToClass(representativeRepository.findByDataflowIdAndEmail(dataflowId, email));
  }

  /**
   * Find representatives by dataflow and dataprovider list.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderIdList the data provider id list
   * @return the list
   */
  @Override
  public List<RepresentativeVO> findRepresentativesByDataflowIdAndDataproviderList(Long dataflowId,
      List<Long> dataProviderIdList) {
    return representativeMapper.entityListToClass(representativeRepository
        .findByDataflowIdAndDataProviderIdIn(dataflowId, dataProviderIdList));
  }


  /**
   * Export file.
   *
   * @param dataflowId the dataflow id
   * @return the byte[]
   * @throws EEAException the EEA exception
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Override
  public byte[] exportFile(Long dataflowId) throws EEAException, IOException {
    // we create the csv
    StringWriter writer = new StringWriter();
    try (CSVWriter csvWriter = new CSVWriter(writer, delimiter, CSVWriter.DEFAULT_QUOTE_CHARACTER,
        CSVWriter.DEFAULT_ESCAPE_CHARACTER, CSVWriter.DEFAULT_LINE_END)) {
      List<String> headers = new ArrayList<>();
      headers.add(REPRESENTING);
      headers.add(EMAIL);
      csvWriter.writeNext(headers.stream().toArray(String[]::new), false);
      int nHeaders = 2;
      String[] fieldsToWrite = new String[nHeaders];

      // we find all representatives and add all representatives
      List<Representative> representativeList =
          representativeRepository.findAllByDataflow_Id(dataflowId);
      for (Representative representative : representativeList) {
        if (CollectionUtils.isEmpty(representative.getLeadReporters())) {
          fieldsToWrite[0] = representative.getDataProvider().getCode();
          fieldsToWrite[1] = "";
          csvWriter.writeNext(fieldsToWrite);
        } else {
          List<String> usersRepresentative = representative.getLeadReporters().stream()
              .map(LeadReporter::getEmail).collect(Collectors.toList());
          usersRepresentative.stream().forEach(users -> {
            fieldsToWrite[0] = representative.getDataProvider().getCode();
            fieldsToWrite[1] = users;
            csvWriter.writeNext(fieldsToWrite);
          });
        }

      }
    } catch (IOException e) {
      LOG.error("Error in exporting representatives for dataflowId {} Message: {}", dataflowId, EEAErrorMessage.CSV_FILE_ERROR, e);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in exportFile for dataflowId {}. Message: {}", dataflowId, e.getMessage());
      throw e;
    }
    // Once read we convert it to string
    String csv = writer.getBuffer().toString();

    return csv.getBytes();
  }

  /**
   * Export template reporters file.
   *
   * @param groupId the group id
   * @return the byte[]
   * @throws EEAException the EEA exception
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Override
  public byte[] exportTemplateReportersFile(Long groupId) throws EEAException, IOException {
    // we create the csv
    StringWriter writer = new StringWriter();
    try (CSVWriter csvWriter = new CSVWriter(writer, delimiter, CSVWriter.DEFAULT_QUOTE_CHARACTER,
        CSVWriter.DEFAULT_ESCAPE_CHARACTER, CSVWriter.DEFAULT_LINE_END)) {
      List<String> headers = new ArrayList<>();
      headers.add(REPRESENTING);
      headers.add(EMAIL);
      csvWriter.writeNext(headers.stream().toArray(String[]::new), false);
      int nHeaders = 2;
      String[] fieldsToWrite = new String[nHeaders];

      // we find all dataprovider for group id
      List<DataProvider> dataProviderList =
          dataProviderRepository.findAllByDataProviderGroup_id(groupId);
      for (DataProvider dataProvider : dataProviderList) {
        fieldsToWrite[0] = dataProvider.getCode();
        csvWriter.writeNext(fieldsToWrite);

      }
    } catch (IOException e) {
      LOG.error(EEAErrorMessage.CSV_FILE_ERROR, e);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in exportTemplateReportersFile for groupId {}. Message: {}", groupId, e.getMessage());
      throw e;
    }
    // Once read we convert it to string
    String csv = writer.getBuffer().toString();

    return csv.getBytes();
  }

  /**
   * Import lead reporters file.
   *
   * @param dataflowId the dataflow id
   * @param groupId the group id
   * @param file the file
   * @return the byte[]
   * @throws EEAException the EEA exception
   * @throws IOException Signals that an I/O exception has occurred.
   */
  @Override
  @Transactional
  public byte[] importLeadReportersFile(Long dataflowId, Long groupId, MultipartFile file)
      throws EEAException, IOException {

    // We create the CSV used to inform about the import results
    StringWriter writer = new StringWriter();
    try (CSVWriter csvWriter = new CSVWriter(writer, delimiter, CSVWriter.DEFAULT_QUOTE_CHARACTER,
        CSVWriter.DEFAULT_ESCAPE_CHARACTER, CSVWriter.DEFAULT_LINE_END)) {

      List<String> headers = new ArrayList<>(Arrays.asList(REPRESENTING, EMAIL, IMPORTED));
      csvWriter.writeNext(headers.stream().toArray(String[]::new), false);
      int nHeaders = headers.size();

      List<DataProvider> dataProviderList =
          dataProviderRepository.findAllByDataProviderGroup_id(groupId);

      String content = new String(file.getBytes());
      List<String> everyLines = new ArrayList<>(Arrays.asList(content.split("\n")));
      // Removes the headers to be able to parse the Lead Reporters info
      everyLines.remove(0);

      List<Representative> representativeList = fillImportLeadReporterResults(everyLines,
          dataProviderList, nHeaders, csvWriter, dataflowId);

      // Add the imported lead reporters whose email and country code was alright to the repository
      if (!Collections.isEmpty(representativeList)) {
        representativeRepository.saveAll(representativeList);
      }
    } catch (IOException e) {
      LOG.error(EEAErrorMessage.CSV_FILE_ERROR, e);
    } catch (IndexOutOfBoundsException e) {
      LOG.error(EEAErrorMessage.DATA_FILE_ERROR, e);
      throw new EEAException(EEAErrorMessage.DATA_FILE_ERROR);
    } catch (EEAException e) {
      LOG.error(EEAErrorMessage.DATAFLOW_NOTFOUND, e);
      throw new EEAException(EEAErrorMessage.DATAFLOW_NOTFOUND);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in importLeadReportersFile for dataflowId {} and groupId {}. Message: {}", dataflowId, groupId, e.getMessage());
      throw e;
    }

    // Converts the read buffer to string and write it into the CSV file
    String csv = writer.getBuffer().toString();

    return csv.getBytes();
  }

  /**
   * Imports and replaces lead reporters from a CSV file for a specific dataflow and group.
   * <p>
   * This method performs the following operations:
   * - Parses the uploaded CSV file to extract lead reporter details (country code and email).
   * - Identifies lead reporters to be retained or removed based on the imported data.
   * - Updates existing representatives with the imported lead reporters.
   * - Deletes obsolete lead reporters not present in the import.
   * - Generates a CSV summary of the operation as a byte array.
   * </p>
   *
   * @param dataflowId the unique identifier of the dataflow to which the lead reporters belong.
   * @param groupId the unique identifier of the group associated with the data providers.
   * @param file the CSV file containing the new lead reporters' details.
   * @return a byte array representing the CSV summary of the operation.
   * @throws EEAException if there is an error related to the dataflow or business logic.
   * @throws IOException if there is an issue reading the uploaded file.
   */

  @Override
  @Transactional
  public byte[] importAndReplaceLeadReportersFile(Long dataflowId, Long groupId, MultipartFile file)
          throws EEAException, IOException {

    StringWriter writer = new StringWriter();
    try (CSVWriter csvWriter = new CSVWriter(writer, delimiter, CSVWriter.DEFAULT_QUOTE_CHARACTER,
            CSVWriter.DEFAULT_ESCAPE_CHARACTER, CSVWriter.DEFAULT_LINE_END)) {

      List<String> headers = new ArrayList<>(Arrays.asList(REPRESENTING, EMAIL, IMPORTED));
      int nHeaders = headers.size();
      String content = new String(file.getBytes());

      //Parse File
      csvWriter.writeNext(headers.stream().toArray(String[]::new), false);
      List<String> everyLines = new ArrayList<>(Arrays.asList(content.split("\n")));
      everyLines.remove(0);

      // Fetch necessary data
      List<DataProvider> dataProviderList = dataProviderRepository.findAllByDataProviderGroup_id(groupId);
      Map<String, Set<String>> importedEmailsByCountry = preReadCountryCodesFromFile(everyLines);
      List<Representative> existingRepresentatives = representativeRepository
              .findAllByDataflow_Id(dataflowId);

      Set<Long> leadReportersToDelete = identifyLeadReportersToDelete(existingRepresentatives, importedEmailsByCountry);

      List<Representative> representativeList = fillImportLeadReporterResults(
              everyLines, dataProviderList, nHeaders, csvWriter, dataflowId);

      //Add the imported lead reporters whose email and country code to the repository
      if (!Collections.isEmpty(representativeList)) {
        representativeRepository.saveAll(representativeList);
      }

      // Remove the deleted lead reporters from representatives with matching country codes
      updateRepresentatives(existingRepresentatives, importedEmailsByCountry);

      //Delete lead reporters by country code
      for (Long leadReporterId : leadReportersToDelete) {
          deleteLeadReporter(leadReporterId);
      }
    } catch (IOException e) {
      LOG.error(EEAErrorMessage.CSV_FILE_ERROR, e);
    } catch (IndexOutOfBoundsException e) {
      LOG.error(EEAErrorMessage.DATA_FILE_ERROR, e);
      throw new EEAException(EEAErrorMessage.DATA_FILE_ERROR);
    } catch (EEAException e) {
      LOG.error(EEAErrorMessage.DATAFLOW_NOTFOUND, e);
      throw new EEAException(EEAErrorMessage.DATAFLOW_NOTFOUND);
    } catch (Exception e) {
      LOG.error("Unexpected error! Error in importLeadReportersFile for dataflowId {} and groupId {}. Message: {}", dataflowId, groupId, e.getMessage());
      throw e;
    }

    // Converts the read buffer to string and write it into the CSV file
    String csv = writer.getBuffer().toString();

      try {
        writer.close();
      } catch (IOException e) {
        LOG.warn("Failed to close StringWriter", e);
      }
      
    return csv.getBytes();
  }

  /**
   * @param lines
   * @return
   */
  public Map<String, Set<String>> preReadCountryCodesFromFile(List<String> lines) {
    Map<String, Set<String>> countryEmailsMap = new HashMap<>();

    for (String line : lines) {
      String[] dataLine = line.split("[" + delimiter + "]");
      String countryCode = dataLine[0].replace("\"", "").trim();
      String email = dataLine[1].replace("\"", "").trim();

      // Add email to the set of emails for the corresponding country
      countryEmailsMap
              .computeIfAbsent(countryCode, k -> new HashSet<>())
              .add(email.toLowerCase()); // Ensure case-insensitivity for email matching
    }
    return countryEmailsMap;
  }

  /**
   * Fill import lead reporter results.
   *
   * @param everyLines the every lines
   * @param dataProviderList the data provider list
   * @param headerSize the header size
   * @param csvWriter the csv writer
   * @param dataflowId the dataflow id
   * @return the list
   * @throws EEAException the EEA exception
   */
  private List<Representative> fillImportLeadReporterResults(List<String> everyLines,
      List<DataProvider> dataProviderList, int headerSize, CSVWriter csvWriter, Long dataflowId)
      throws EEAException {

    List<String> countryCodeList =
        dataProviderList.stream().map(DataProvider::getCode).collect(Collectors.toList());
    List<Representative> representativeList = new ArrayList<>();

    String[] fieldsToWrite = new String[headerSize];

    for (String representativeData : everyLines) {
      String[] dataLine = representativeData.split("[" + delimiter + "]");
      String countryCode = dataLine[0].replace("\"", "");
      String email = "";
      UserRepresentationVO user = null;
      if (dataLine.length == 2 && null != dataLine[1]) {
        email = dataLine[1].replace("\"", "").replace("\r", "");
        if (StringUtils.isNotBlank(email)) {
          user = userManagementControllerZull.getUserByEmail(email.toLowerCase());
        }
      }

      fieldsToWrite[0] = countryCode;
      fieldsToWrite[1] = email.toLowerCase();
      fieldsToWrite[2] = addLeadReporter(countryCodeList, countryCode, dataProviderList, dataflowId,
          email.toLowerCase(), representativeList, user);
      csvWriter.writeNext(fieldsToWrite);
    }
    return representativeList;
  }

  /**
   * Creates the lead reporter.
   *
   * @param representativeId the representative id
   * @param leadReporterVO the lead reporter VO
   * @return the long
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public Long createLeadReporter(Long representativeId, LeadReporterVO leadReporterVO)
      throws EEAException {

    String email = leadReporterVO.getEmail().toLowerCase();
    leadReporterVO.setEmail(email);
    Representative representative =
        representativeRepository.findById(representativeId).orElse(null);

    if (representative == null) {
      throw new EEAException(EEAErrorMessage.REPRESENTATIVE_NOT_FOUND);
    }
    if (representative.getLeadReporters().stream()
        .anyMatch(reporter -> email.equals(reporter.getEmail()))) {
      throw new EEAException(EEAErrorMessage.USER_AND_COUNTRY_EXIST);
    }
    LeadReporter leadReporter = leadReporterMapper.classToEntity(leadReporterVO);
    leadReporter.setRepresentative(representative);
    LOG.info("Insert new lead reporter relation to representative: {}", representativeId);

    UserRepresentationVO user = userManagementControllerZull.getUserByEmail(email);
    if (user == null) {
      leadReporter.setInvalid(true);
    } else {
      leadReporter.setInvalid(false);
      modifyLeadReporterPermissions(email, representative, false);
    }
    return leadReporterRepository.save(leadReporter).getId();

  }

  /**
   * Update lead reporter.
   *
   * @param leadReporterVO the lead reporter VO
   * @return the long
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public Long updateLeadReporter(LeadReporterVO leadReporterVO) throws EEAException {

    // load old reporter
    LeadReporter leadReporter = leadReporterRepository.findById(leadReporterVO.getId())
        .orElseThrow(() -> new EEAException(EEAErrorMessage.REPRESENTATIVE_NOT_FOUND));
    if (leadReporterVO.getRepresentativeId() != null) {
      Representative representative =
          representativeRepository.findById(leadReporterVO.getRepresentativeId()).orElse(null);
      if (representative == null) {
        throw new EEAException(EEAErrorMessage.REPRESENTATIVE_NOT_FOUND);
      }
      if (!leadReporterVO.getRepresentativeId().equals(leadReporter.getRepresentative().getId())) {
        throw new EEAException(EEAErrorMessage.REPRESENTATIVE_NOT_FOUND);
      }
      if (leadReporterVO.getEmail() != null) {
        leadReporterVO.setEmail(leadReporterVO.getEmail().toLowerCase());
        UserRepresentationVO newUser =
            userManagementControllerZull.getUserByEmail(leadReporterVO.getEmail().toLowerCase());
        leadReporter.setInvalid(newUser == null ? true : false);
        if (null != representative.getLeadReporters() && representative.getLeadReporters().stream()
            .filter(reporter -> !Boolean.TRUE.equals(leadReporter.getInvalid())
                && leadReporterVO.getEmail().equalsIgnoreCase(reporter.getEmail()))
            .collect(Collectors.counting()) == 1) {
          modifyLeadReporterPermissions(leadReporter.getEmail().toLowerCase(), representative,
              false);
          leadReporter.setEmail(leadReporterVO.getEmail());
        } else if (null != representative.getLeadReporters()
            && representative.getLeadReporters().stream()
                .filter(reporter -> !Boolean.TRUE.equals(leadReporter.getInvalid())
                    && leadReporterVO.getEmail().equalsIgnoreCase(reporter.getEmail()))
                .collect(Collectors.counting()) == 0) {
          modifyLeadReporterPermissions(leadReporterVO.getEmail(), representative, false);
          leadReporter.setEmail(leadReporterVO.getEmail());
        }
        leadReporter.setRepresentative(representative);
      }

    }

    // save changes
    return leadReporterRepository.save(leadReporter).getId();
  }

  /**
   * Delete lead reporter.
   *
   * @param leadReporterId the lead reporter id
   * @throws EEAException the EEA exception
   */
  @Override
  @Transactional
  public void deleteLeadReporter(Long leadReporterId) throws EEAException {
    Optional<LeadReporter> leadReporter = leadReporterRepository.findById(leadReporterId);
    if (leadReporter.isPresent()) {
      modifyLeadReporterPermissions(leadReporter.get().getEmail(),
          leadReporter.get().getRepresentative(), true);

      final UserRepresentationVO user = userManagementControllerZull.getUserByEmail(leadReporter.get().getEmail());
      dataSetControllerZuul.clearDatasetTableForUser(user.getUsername());

    }
    leadReporterRepository.deleteById(leadReporterId);
  }

  /**
   * Validate lead reporters.
   *
   * @param dataflowId the dataflow id
   * @param sendNotification the send notification
   * @throws EEAException the EEA exception
   */
  @Transactional
  @Async
  @Override
  public void validateLeadReporters(Long dataflowId, boolean sendNotification) throws EEAException {
    List<RepresentativeVO> representativeList = getRepresetativesByIdDataFlow(dataflowId);

    try {
      for (RepresentativeVO representative : representativeList) {
        List<LeadReporterVO> leadReporterList = representative.getLeadReporters().stream().filter(
            leadReporterVO -> leadReporterVO.getInvalid() != null && leadReporterVO.getInvalid())
            .collect(Collectors.toList());

        for (LeadReporterVO leadReporter : leadReporterList) {
          updateLeadReporter(leadReporter);
        }
      }

      if (sendNotification) {
        NotificationVO notificationVO = NotificationVO.builder()
            .user(SecurityContextHolder.getContext().getAuthentication().getName())
            .dataflowId(dataflowId).build();

        kafkaSenderUtils.releaseNotificableKafkaEvent(
            EventType.VALIDATE_LEAD_REPORTERS_COMPLETED_EVENT, null, notificationVO);
      }

      LOG.info("Successfully validated lead reporters for dataflowId {}", dataflowId);

    } catch (Exception e) {
      LOG.error("An error was produced while validating lead reporters for dataflow {}", dataflowId,
          e);
      if (sendNotification) {
        NotificationVO notificationVO = NotificationVO.builder()
            .user(SecurityContextHolder.getContext().getAuthentication().getName())
            .dataflowId(dataflowId).build();

        kafkaSenderUtils.releaseNotificableKafkaEvent(
            EventType.VALIDATE_LEAD_REPORTERS_FAILED_EVENT, null, notificationVO);
      }
    }

  }

  /**
   * @param existingRepresentatives
   * @param importedEmailsByCountry
   * @return
   */
  private Set<Long> identifyLeadReportersToDelete(
          List<Representative> existingRepresentatives,
          Map<String, Set<String>> importedEmailsByCountry
  ) {
    Set<Long> leadReportersToDelete = new HashSet<>();
    for (Representative representative : existingRepresentatives) {
      String countryCode = representative.getDataProvider().getCode();
      if (importedEmailsByCountry.containsKey(countryCode)) {
        Set<String> importedEmails = importedEmailsByCountry.get(countryCode);
        for (LeadReporter leadReporter : representative.getLeadReporters()) {
          if (!importedEmails.contains(leadReporter.getEmail().toLowerCase())) {
            leadReportersToDelete.add(leadReporter.getId());
          }
        }
      }
    }
    return leadReportersToDelete;
  }


  /**
   * Update representative visibility restrictions.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderId the data provider id
   * @param restrictFromPublic the restrict from public
   */
  @Override
  public void updateRepresentativeVisibilityRestrictions(Long dataflowId, Long dataProviderId,
      boolean restrictFromPublic) {
    representativeRepository.updateRepresentativeVisibilityRestrictions(dataflowId, dataProviderId,
        restrictFromPublic);
  }

  /**
   * @param existingRepresentatives
   * @param importedEmailsByCountry
   */
  private void updateRepresentatives(
          List<Representative> existingRepresentatives,
          Map<String, Set<String>> importedEmailsByCountry
  ) {
    for (Representative representative : existingRepresentatives) {
      String countryCode = representative.getDataProvider().getCode();
      if (importedEmailsByCountry.containsKey(countryCode)) {
        Set<String> importedEmails = importedEmailsByCountry.get(countryCode);
        List<LeadReporter> updatedLeadReporters = representative.getLeadReporters().stream()
                .filter(leadReporter -> importedEmails.contains(leadReporter.getEmail().toLowerCase()))
                .collect(Collectors.toList());
        representative.setLeadReporters(updatedLeadReporters);
        representativeRepository.save(representative);
      }
    }
  }

  /**
   * Authorize by representative id.
   *
   * @param representativeId the representative id
   * @return true, if successful
   */
  @Override
  public boolean authorizeByRepresentativeId(Long representativeId) {

    boolean isAuthorized = false;

    if (null != representativeId) {
      Representative representative =
          representativeRepository.findById(representativeId).orElse(null);
      if (null != representative) {
        Dataflow dataflow = representative.getDataflow();
        if (null != dataflow) {
          EeaSecurityExpressionRoot eeaSecurityExpressionRoot =
              new EeaSecurityExpressionRoot(SecurityContextHolder.getContext().getAuthentication(),
                  userManagementControllerZull, entityAccessService);
          isAuthorized = eeaSecurityExpressionRoot.secondLevelAuthorize(dataflow.getId(),
              ObjectAccessRoleEnum.DATAFLOW_STEWARD, ObjectAccessRoleEnum.DATAFLOW_CUSTODIAN,
              ObjectAccessRoleEnum.DATAFLOW_STEWARD_SUPPORT);
        }
      }
    }

    return isAuthorized;
  }

  /**
   * Authorize by lead reporter id.
   *
   * @param leadReporterId the lead reporter id
   * @return true, if successful
   */
  @Override
  public boolean authorizeByLeadReporterId(Long leadReporterId) {
    if (null == leadReporterId) {
      return false;
    }
    LeadReporter leadReporter = leadReporterRepository.findById(leadReporterId).orElse(null);
    if (null == leadReporter || null == leadReporter.getRepresentative()) {
      return false;
    }
    return authorizeByRepresentativeId(leadReporter.getRepresentative().getId());
  }

  /**
   * Authorize reporter management.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderId the data provider id
   * @return true, if successful
   */
  @Override
  public boolean authorizeReporterManagement(Long dataflowId, Long dataProviderId) {
    if (null == dataflowId || null == dataProviderId) {
      return false;
    }
    EeaSecurityExpressionRoot eeaSecurityExpressionRoot =
        new EeaSecurityExpressionRoot(SecurityContextHolder.getContext().getAuthentication(),
            userManagementControllerZull, entityAccessService);
    if (eeaSecurityExpressionRoot.secondLevelAuthorize(dataflowId,
        ObjectAccessRoleEnum.DATAFLOW_STEWARD, ObjectAccessRoleEnum.DATAFLOW_CUSTODIAN)
        || eeaSecurityExpressionRoot.hasRole("ADMIN")) {
      return true;
    }
    // a lead reporter can only manage the reporters of the data provider they represent
    UserRepresentationVO user = userManagementControllerZull.getUserByUserId();
    if (null == user || null == user.getEmail()) {
      return false;
    }
    String email = user.getEmail();
    return representativeRepository.findByDataProviderIdAndDataflowId(dataProviderId, dataflowId)
        .orElse(java.util.Collections.emptyList()).stream()
        .filter(representative -> null != representative.getLeadReporters())
        .flatMap(representative -> representative.getLeadReporters().stream())
        .anyMatch(leadReporter -> email.equalsIgnoreCase(leadReporter.getEmail()));
  }


  /**
   * Gets the provider ids.
   *
   * @return the provider ids
   * @throws EEAException the EEA exception
   */
  @Override
  public List<Long> getProviderIds() throws EEAException {
    List<DataProviderVO> dataProviders = null;
    List<Long> list = new ArrayList<>();

    try {
      String countryCode = getCountryCodeNC();
      if (null != countryCode) {
        dataProviders = findDataProvidersByCode(countryCode);
      } else {
        throw new EEAException(EEAErrorMessage.UNAUTHORIZED);
      }

      list = dataProviders.stream().map(DataProviderVO::getId).collect(Collectors.toList());
    } catch (EEAException e) {
      LOG.error("Unexpected error! Could not retrieve provider ids.", e);
      throw e;
    } catch (Exception e) {
      LOG.error("Unexpected error! Could not retrieve provider ids.", e);
    }

    return list;
  }


  /**
   * Find fme users.
   *
   * @return the list
   */
  @Override
  public List<FMEUserVO> findFmeUsers() {
    return fmeUserMapper.entityListToClass(fmeUserRepository.findAll());
  }

  /**
   * Check restrict from public.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderId the data provider id
   * @return true, if successful
   * @throws EEAException the EEA exception
   */
  @Override
  public boolean checkRestrictFromPublic(Long dataflowId, Long dataProviderId) throws EEAException {
    boolean restrict = true;
    List<RepresentativeVO> representatives = getRepresetativesByIdDataFlow(dataflowId);
    if (null == representatives) {
      throw new EEAException(EEAErrorMessage.REPRESENTATIVE_NOT_FOUND);
    }
    for (RepresentativeVO representative : representatives) {
      if (representative.getDataProviderId().equals(dataProviderId)) {
        restrict = representative.isRestrictFromPublic();
      }
    }
    return restrict;
  }

  /**
   * Check if data have been release.
   *
   * @param dataflowId the dataflow id
   * @param dataProviderId the data provider id
   * @return true, if successful
   * @throws EEAException the EEA exception
   */
  @Override
  public boolean checkDataHaveBeenRelease(Long dataflowId, Long dataProviderId)
      throws EEAException {
    boolean isReleased = true;
    List<ReportingDatasetVO> reportings =
        datasetMetabaseController.findReportingDataSetIdByDataflowId(dataflowId, dataProviderId);
    if (null == reportings) {
      throw new EEAException(EEAErrorMessage.DATASET_NOTFOUND);
    }
    for (ReportingDatasetVO reporting : reportings) {
      if (reporting.getDataProviderId().equals(dataProviderId)
          && (Boolean.FALSE.equals(reporting.getIsReleased())
              || reporting.getIsReleased() == null)) {
        isReleased = false;
      }
    }
    return isReleased;
  }

  /**
   * @param dataProviderVO the data provider to be created
   * @return the created data provider
   * @throws EEAException
   */
  public void updateProvider(DataProviderVO dataProviderVO) throws Exception {
    Optional<DataProvider> optionalDataProvider = dataProviderRepository.findById(dataProviderVO.getId());
    DataProvider dataProvider = optionalDataProvider.orElseThrow(() ->
            new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.UPDATING_PROVIDER_NULL_OBJECT));

    List<DataProvider> allDataProviders = dataProviderRepository.findAllByDataProviderGroup_id(dataProvider.getDataProviderGroup().getId());

    Predicate<DataProvider> haveSameLabel = dataProviderEntity->
        dataProviderEntity.getLabel().equals(dataProviderVO.getLabel());

    boolean sameLabelExists = allDataProviders.stream()
            .anyMatch(dataProviderEntity ->
                    dataProviderEntity != null &&
                    haveSameLabel.test(dataProviderEntity));

    if (sameLabelExists == true) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.UPDATING_PROVIDER_FAILED_LABEL_EXISTS);
    }

    // Duplicate the incoming data provider object
    DataProvider updatedDataProvider = new DataProvider();
    updatedDataProvider.setId(dataProvider.getId());
    updatedDataProvider.setCode(dataProvider.getCode());
    updatedDataProvider.setRepresentatives(dataProvider.getRepresentatives());
    updatedDataProvider.setDataProviderGroup(dataProvider.getDataProviderGroup());
    // update label
    updatedDataProvider.setLabel(dataProviderVO.getLabel());

    dataProviderRepository.save(updatedDataProvider);

    // release notification
    NotificationVO notificationVO = NotificationVO.builder()
            .user(SecurityContextHolder.getContext().getAuthentication().getName())
            .providerId(dataProviderVO.getId())
            .providerLabel(dataProviderVO.getLabel())
            .build();

    kafkaSenderUtils.releaseNotificableKafkaEvent(
            EventType.UPDATE_ORGANIZATION_COMPLETED_EVENT, null, notificationVO);
  }

  /**
   * @param dataProviderVO the data provider to be created
   * @return the created data provider
   * @throws EEAException
   */
  public void createProvider(DataProviderVO dataProviderVO) throws Exception {
    List<DataProvider> dataProviderList = dataProviderRepository.findAllByDataProviderGroup_id(dataProviderVO.getGroupId());
    String code = dataProviderVO.getCode();

    if (dataProviderList.stream().anyMatch(dataProvider -> dataProvider.getCode().equals(code))) {
      LOG.error("Could not create data provider. Data provider with name: " + dataProviderVO.getLabel() + " and code: " + dataProviderVO.getCode() + " in group id: " + dataProviderVO.getGroupId() + " already exists.");
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.DUPLICATE_PROVIDER_CODE);
    }
    if (StringUtils.isEmpty(dataProviderVO.getLabel()) || StringUtils.isEmpty(code) || dataProviderVO.getGroupId() == null) {
      LOG.error("Could not create data provider. Label, code, and groupId must not be empty or null");
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.EMPTY_PROVIDER_DETAILS);
    }

    try {
      dataProviderRepository.saveDataProvider(dataProviderVO.getLabel(), dataProviderVO.getCode(), dataProviderVO.getGroupId());
    } catch (Exception e) {
      LOG.error("Could not create data provider with name: " + dataProviderVO.getLabel() + " and code: " + dataProviderVO.getCode() + " in group id: " + dataProviderVO.getGroupId() + ". Message: " + e.getMessage());
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, EEAErrorMessage.CREATING_PROVIDER);
    }

    // retrieve created data provider / company
    DataProviderGroup dataProviderGroup = new DataProviderGroup();
    dataProviderGroup.setId(dataProviderVO.getGroupId());
    DataProvider createdDataProvider = dataProviderRepository.findByDataProviderGroupAndCode(dataProviderGroup, dataProviderVO.getCode());

    // release notification
    NotificationVO notificationVO = NotificationVO.builder()
        .user(SecurityContextHolder.getContext().getAuthentication().getName())
        .providerId(createdDataProvider.getId())
        .providerLabel(createdDataProvider.getLabel())
        .build();

    kafkaSenderUtils.releaseNotificableKafkaEvent(
        EventType.CREATE_ORGANIZATION_COMPLETED_EVENT, null, notificationVO);
  }

  /**
   * Modify lead reporter permissions.
   *
   * @param email the email
   * @param representative the representative
   * @param remove the remove
   */
  private void modifyLeadReporterPermissions(String email, Representative representative,
      boolean remove) {
    if (userManagementControllerZull.getUserByEmail(email.toLowerCase()) != null) {
      if (Boolean.TRUE.equals(representative.getHasDatasets())) {
        List<ResourceAssignationVO> assignments = new ArrayList<>();
        // get datasetId
        List<ReportingDatasetVO> datasets =
            datasetMetabaseController.findReportingDataSetIdByDataflowIdAndProviderId(
                representative.getDataflow().getId(), representative.getDataProvider().getId());
        // assign resource to lead reporter
        List<Long> datasetsIds = new ArrayList<>();
        for (ReportingDatasetVO dataset : datasets) {
          assignments.add(
              createAssignments(dataset.getId(), email, ResourceGroupEnum.DATASET_LEAD_REPORTER));
          datasetsIds.add(dataset.getId());
        }
        // assign reference to lead reporter
        List<ReferenceDatasetVO> references = referenceDatasetControllerZuul
            .findReferenceDatasetByDataflowId(representative.getDataflow().getId());
        for (ReferenceDatasetVO referenceDatasetVO : references) {
          assignments.add(createAssignments(referenceDatasetVO.getId(), email,
              ResourceGroupEnum.REFERENCEDATASET_LEAD_REPORTER));
        }

        // Assign Dataflow-%s-LEAD_REPORTER
        if (!remove || !hasOtherReportingsByDataflow(email, representative, datasetsIds)) {
          assignments.add(createAssignments(representative.getDataflow().getId(), email,
              ResourceGroupEnum.DATAFLOW_LEAD_REPORTER));
        }

        if (!remove) {
          userManagementControllerZull.addContributorsToResources(assignments);
        } else {
          if (CollectionUtils.isNotEmpty(assignments)) {
            userManagementControllerZull.removeContributorsFromResources(assignments);
          }
        }
      }
    } else {
      LOG.info(
          "Permissions were not assigned or deleted because the email pertains to a temporary Lead Reporter. Email: {}",
          email);
    }
  }

  /**
   * Checks for other reportings by dataflow.
   *
   * @param email the email
   * @param representative the representative
   * @param datasetIds the dataset ids
   * @return true, if successful
   */
  private boolean hasOtherReportingsByDataflow(String email, Representative representative,
      List<Long> datasetIds) {
    boolean result = false;
    List<ResourceAccessVO> resources = userManagementControllerZull.getResourcesByUserEmail(email);
    List<ReportingDatasetVO> reportings = datasetMetabaseController
        .findReportingDataSetIdByDataflowId(representative.getDataflow().getId(), null);
    if (!CollectionUtils.isEmpty(resources) && !CollectionUtils.isEmpty(reportings)) {
      for (ReportingDatasetVO reportingDatasetVO : reportings) {
        if (!datasetIds.contains(reportingDatasetVO.getId())) {
          for (ResourceAccessVO resourceAccessVO : resources) {
            if (ResourceTypeEnum.DATASET.equals(resourceAccessVO.getResource())
                && SecurityRoleEnum.LEAD_REPORTER.equals(resourceAccessVO.getRole())
                && reportingDatasetVO.getId().equals(resourceAccessVO.getId())) {
              result = true;
            }
          }
        }
      }
    }
    return result;
  }


  /**
   * Creates the assignments.
   *
   * @param id the id
   * @param email the email
   * @param group the group
   * @return the resource assignation VO
   */
  private ResourceAssignationVO createAssignments(Long id, String email, ResourceGroupEnum group) {

    ResourceAssignationVO resource = new ResourceAssignationVO();
    resource.setResourceId(id);
    resource.setEmail(email);
    resource.setResourceGroup(group);

    return resource;
  }

  /**
   * Gets the country code NC.
   *
   * @return the country code NC
   */
  private String getCountryCodeNC() {
    // by filtering when mapping we reduce the iteration times.
    String countryCode = SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
            .map(authority -> ((GrantedAuthority) authority).getAuthority())
            .filter(auth -> auth != null && auth.contains(ROLE_PROVIDER))
            .map(auth -> {
              LOG.info("auth: {}", auth);
              String[] roleSplit = auth.split(REGEX);
              return roleSplit.length > 1 ? roleSplit[1] : null; // split result should be valid
            })
            .filter(Objects::nonNull) // nulls are filtered out
            .findFirst()
            .orElse(null);
    return countryCode;
  }


  /**
   * Adds the lead reporter.
   *
   * @param countryCodeList the country code list
   * @param countryCode the country code
   * @param dataProviderList the data provider list
   * @param dataflowId the dataflow id
   * @param email the email
   * @param representativeList the representative list
   * @param user the user
   * @return the string
   * @throws EEAException the EEA exception
   */
  private String addLeadReporter(List<String> countryCodeList, String countryCode,
      List<DataProvider> dataProviderList, Long dataflowId, String email,
      List<Representative> representativeList, UserRepresentationVO user) throws EEAException {

    String importResult = "";

    Dataflow dataflow = dataflowRepository.findById(dataflowId).orElse(null);

    if (dataflow == null) {
      throw new EEAException("Couldn't find a dataflow with the provided Id");
    }

    String dataProviderType =
        TypeDataflowEnum.BUSINESS.equals(dataflow.getType()) ? "company" : "country";

    if (!countryCodeList.contains(countryCode)) {
      importResult = "Error during import, " + dataProviderType + " code doesn't correspond to a "
          + dataProviderType + " in ReportNet";
    } else {
      importResult = prepareImportResult(countryCode, dataProviderList, email, representativeList,
          user, importResult, dataflow);

    }
    return importResult;
  }

  /**
   * Prepare import result.
   *
   * @param countryCode the country code
   * @param dataProviderList the data provider list
   * @param email the email
   * @param representativeList the representative list
   * @param user the user
   * @param importResult the import result
   * @param dataflow the dataflow
   * @return the string
   */
  private String prepareImportResult(String countryCode, List<DataProvider> dataProviderList,
      String email, List<Representative> representativeList, UserRepresentationVO user,
      String importResult, Dataflow dataflow) {
    DataProvider dataProvider = dataProviderList.stream()
        .filter(dataProv -> countryCode.equalsIgnoreCase(dataProv.getCode())).findFirst()
        .orElse(null);

    if (null != dataProvider
        && (null == representativeRepository.findOneByDataflowIdAndDataProviderIdUserMail(
            dataflow.getId(), dataProvider.getId(), email.toLowerCase()))) {

      Representative representative = representativeList.stream()
          .filter(rep -> dataProvider.getId().equals(rep.getDataProvider().getId())).findFirst()
          .orElse(representativeRepository.findOneByDataflow_IdAndDataProvider_Id(dataflow.getId(),
              dataProvider.getId()));

      Pattern p = Pattern.compile(EMAIL_REGEX);
      Matcher m = p.matcher(email);


      // If the representative exists we don't create it again
      if (null == representative) {
        importResult = createRepresentativeAndLeadReporter(email, representativeList, user,
            dataflow, dataProvider);
      } else {
        if (!email.isBlank()) {
          if (m.matches()) {
            importResult = createLeadReporterWhenRepresentativeExists(email, representativeList,
                user, representative);
          } else {
            importResult = KO_INVALID_EMAIL;
          }
        } else {
          importResult = KO_REPRESENTATIVE_ALREADY_EXISTS;
        }
      }

    }
    return importResult;
  }

  /**
   * Creates the lead reporter when representative exists.
   *
   * @param email the email
   * @param representativeList the representative list
   * @param user the user
   * @param representative the representative
   * @return the string
   */
  private String createLeadReporterWhenRepresentativeExists(String email,
      List<Representative> representativeList, UserRepresentationVO user,
      Representative representative) {
    String importResult = "";
    List<LeadReporter> leadReporters = representative.getLeadReporters();
    if (StringUtils.isNotBlank(email)) {
      final String innerEmail = email.toLowerCase();
      if (leadReporters.stream().noneMatch(rep -> innerEmail.equals(rep.getEmail()))) {
        LeadReporter leadReporter = new LeadReporter();
        leadReporter.setRepresentative(representative);
        leadReporter.setEmail(innerEmail);
        if (null == user) {
          leadReporter.setInvalid(true);
        } else {
          leadReporter.setInvalid(false);
          modifyLeadReporterPermissions(email, representative, false);
        }
        leadReporters.add(leadReporter);
        representative.setLeadReporters(leadReporters);
        importResult = OK_IMPORT;
      } else {
        importResult = KO_ALREADY_EXISTS;
      }
    }
    if (!representativeList.contains(representative)) {
      representativeList.add(representative);
    }

    return importResult;
  }

  /**
   * Creates the representative and lead reporter.
   *
   * @param email the email
   * @param representativeList the representative list
   * @param user the user
   * @param dataflow the dataflow
   * @param dataProvider the data provider
   * @return the string
   */
  private String createRepresentativeAndLeadReporter(String email,
      List<Representative> representativeList, UserRepresentationVO user, Dataflow dataflow,
      DataProvider dataProvider) {
    String importResult;
    Representative representative;
    DataProvider dataProviderNew = new DataProvider();
    representative = new Representative();
    dataProviderNew.setId(dataProvider.getId());
    representative.setDataflow(dataflow);
    representative.setDataProvider(dataProviderNew);
    representative.setReceiptDownloaded(false);
    representative.setReceiptOutdated(false);
    representative.setHasDatasets(false);
    representative.setId(0L);
    Pattern p = Pattern.compile(EMAIL_REGEX);
    Matcher m = p.matcher(email);
    if (StringUtils.isNotBlank(email)) {
      LeadReporter leadReporter = new LeadReporter();
      leadReporter.setRepresentative(representative);
      leadReporter.setEmail(email.toLowerCase());
      if (m.matches()) {
        representative.setLeadReporters(new ArrayList<>(Arrays.asList(leadReporter)));
        if (null == user) {
          leadReporter.setInvalid(true);
        } else {
          leadReporter.setInvalid(false);
          modifyLeadReporterPermissions(email, representative, false);
        }
        importResult = OK_IMPORT;
      } else {
        representative.setLeadReporters(new ArrayList<>());
        importResult = KO_INVALID_EMAIL;
      }
    } else {
      representative.setLeadReporters(new ArrayList<>());
      importResult = OK_IMPORT;
    }
    representativeList.add(representative);
    return importResult;
  }

  /**
   * Find data providers by ids.
   *
   * @param code the code
   * @return the list
   */
  @Override
  public DataProviderVO findDataProviderByCodeAndGroupId(String code, Long groupId) {
    Optional<DataProvider> dataProvider = dataProviderRepository.findFirstByCodeAndDataProviderGroup_id(code, groupId);
    if (dataProvider.isPresent()) {
      return dataProviderMapper.entityToClass(dataProvider.get());
    }
    else return null;
  }

  /**
   * Find data providers by label.
   *
   * @param providerName the provider label
   * @return the list
   */
  public List<DataProviderVO> findDataProvidersByLabel(String providerName) {
    List<DataProvider> dataProviders = dataProviderRepository.findAllByLabel(providerName);
    if (dataProviders != null && !dataProviders.isEmpty()) {
      return dataProviderMapper.entityListToClass(dataProviders);
    }
    else return null;
  }

}
