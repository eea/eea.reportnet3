import { Fragment, useContext, useEffect, useReducer, useRef, useState } from 'react';
import { useLocation, useNavigate, useParams } from 'react-router-dom';

import dayjs from 'dayjs';
import first from 'lodash/first';
import isEmpty from 'lodash/isEmpty';
import isNil from 'lodash/isNil';
import map from 'lodash/map';
import uniq from 'lodash/uniq';
import styles from './Dataflow.module.scss';
import { config } from 'conf';
import { DataflowDraftRequesterHelpConfig } from 'conf/help/dataflow/requester/draft';
import { DataflowReporterHelpConfig } from 'conf/help/dataflow/reporter';
import { DataflowRequesterHelpConfig } from 'conf/help/dataflow/requester';
import { RepresentativeConfig } from 'repositories/config/RepresentativeConfig';
import { routes } from 'conf/routes';

import { ApiKeyDialog } from 'views/_components/ApiKeyDialog';
import { BigButtonList } from './_components/BigButtonList';
import { BigButtonListRepresentative } from './_components/BigButtonListRepresentative';
import { Button } from 'views/_components/Button';
import { Checkbox } from 'views/_components/Checkbox';
import { ConfirmDialog } from 'views/_components/ConfirmDialog';
import { CustomFileUpload } from 'views/_components/CustomFileUpload';
import { DatasetsInfo } from 'views/_components/DatasetsInfo';
import { Dialog } from 'views/_components/Dialog';
import { DownloadFile } from 'views/_components/DownloadFile';
import { MainLayout } from 'views/_components/Layout';
import { ManageBusinessDataflow } from 'views/_components/ManageBusinessDataflow';
import { ManageDataflow } from 'views/_components/ManageDataflow';
import { Menu } from 'views/_components/Menu';
import { PropertiesDialog } from './_components/PropertiesDialog';
import { ReportingObligations } from 'views/_components/ReportingObligations';
import { ManageLeadReporters } from './_components/ManageLeadReporters';
import { ShareRights } from 'views/_components/ShareRights';
import { Spinner } from 'views/_components/Spinner';
import { Title } from 'views/_components/Title';
import { UserList } from 'views/_components/UserList';

import { DataflowService } from 'services/DataflowService';
import { DatasetService } from 'services/DatasetService';
import { RepresentativeService } from 'services/RepresentativeService';
import { SnapshotService } from 'services/SnapshotService';
import { UserRightService } from 'services/UserRightService';
import { UserService } from 'services/UserService';

import { LeftSideBarContext } from 'views/_functions/Contexts/LeftSideBarContext';
import { NotificationContext } from 'views/_functions/Contexts/NotificationContext';
import { ResourcesContext } from 'views/_functions/Contexts/ResourcesContext';
import { UserContext } from 'views/_functions/Contexts/UserContext';

import { dataflowDataReducer } from './_functions/Reducers/dataflowDataReducer';

import { useApplyFilters } from 'views/_functions/Hooks/useApplyFilters';
import { useBreadCrumbs } from 'views/_functions/Hooks/useBreadCrumbs';
import { useCheckNotifications } from 'views/_functions/Hooks/useCheckNotifications';
import { useFilters } from 'views/_functions/Hooks/useFilters';
import { useLeftSideBar } from './_functions/Hooks/useLeftSideBar';
import { useReportingObligations } from 'views/_components/ReportingObligations/_functions/Hooks/useReportingObligations';
import { CurrentPage } from 'views/_functions/Utils';
import { getUrl } from 'repositories/_utils/UrlUtils';
import { TextByDataflowTypeUtils } from 'views/_functions/Utils/TextByDataflowTypeUtils';
import { TextUtils } from 'repositories/_utils/TextUtils';
import { Calendar } from 'views/_components/Calendar';
import { ManagePreparationSets } from './_components/ManagePreparationSets/ManagePreparationSets';
import { ManagePreparationSetsService } from 'services/ManagePreparationSetsService';

export const Dataflow = () => {
  const navigate = useNavigate();
  const { dataflowId, representativeId, code } = useParams();
  const [isUpdatingUserText, setIsUpdatingUserText] = useState(false);

  const exportImportMenuRef = useRef(null);

  const leftSideBarContext = useContext(LeftSideBarContext);
  const notificationContext = useContext(NotificationContext);
  const resourcesContext = useContext(ResourcesContext);
  const userContext = useContext(UserContext);

  const dataflowInitialState = {
    allReportersDeleted: false,
    anySchemaAvailableInPublic: false,
    bigData: false,
    currentUrl: '',
    data: {},
    dataCollectionDueDate: null,
    dataflowType: '',
    dataProviderGroup: {},
    dataProviderId: [],
    dataProviderSelected: {},
    deleteInput: '',
    description: '',
    designDatasetSchemas: [],
    formHasLeadReporters: false,
    hasActiveLocks: false,
    hasCustodianPermissions: false,
    hasEnableEditingDatasets: false,
    hasReporters: false,
    hasRepresentativesWithoutDatasets: false,
    hasWritePermissions: false,
    id: dataflowId,
    isApiKeyDialogVisible: false,
    isAutomaticReportingDeletion: false,
    isBusinessDataflowDialogVisible: false,
    isCitizenScienceDataflowDialogVisible: false,
    isCopyDataCollectionToEUDatasetLoading: false,
    isCreatingPreparationSets: false,
    isDataSchemaCorrect: [],
    isDatasetsInfoDialogVisible: false,
    isDataUpdated: false,
    isDeleteAllLeadReportersDialogVisible: false,
    isDeleteDialogVisible: false,
    isDeletingAllReporters: false,
    isDownloadingUsers: false,
    isExportDialogVisible: false,
    isExportEUDatasetLoading: false,
    isExporting: false,
    isFetchingData: false,
    isImportLeadReportersVisible: false,
    isImportAndReplaceLeadReportersVisible: false,
    isManagePreparationSetsDialogVisible: false,
    isManageReportersDialogVisible: false,
    isManageRequestersDialogVisible: false,
    isManageRolesDialogVisible: false,
    isNationalCoordinator: false,
    isObserver: false,
    isPageLoading: true,
    isPropertiesDialogVisible: false,
    isReceiptLoading: false,
    isReceiptOutdated: false,
    isReleasable: false,
    isReleaseableDialogVisible: false,
    isReleaseDialogVisible: false,
    isReleaseSilentDialogVisible: false,
    isReportingDataflowDialogVisible: false,
    isRightPermissionsChanged: false,
    isSameExpirationDate: false,
    isShowPublicInfoDialogVisible: false,
    isShowPublicInfoUpdating: false,
    isSnapshotDialogVisible: false,
    isUpdatingPermissions: false,
    isUserListVisible: false,
    isUserRightManagementDialogVisible: false,
    isValidateLeadReportersDialogVisible: false,
    isValidateReportersDialogVisible: false,
    name: '',
    obligations: {},
    preparationSetsList: null,
    officialReporting: false,
    useViews:false,
    preparationEnabled: false,
    representative: {},
    representativesImport: false,
    restrictFromPublic: false,
    restrictFromPublicIsUpdating: {},
    selectedPreparationSet: null,
    showPublicInfo: false,
    status: '',
    updatedDatasetSchema: [],
    userRoles: [],
  };

  const [dataflowState, dataflowDispatch] = useReducer(dataflowDataReducer, dataflowInitialState);
  const hasExpirationDate = new Date(dataflowState.obligations?.expirationDate) > new Date();

  const usersTypes = { REPORTERS: 'Reporters', REQUESTERS: 'Requesters' };

  const { resetFiltersState: resetManageLeadReportersState } = useFilters('manageLeadReporters');
  const { resetFiltersState: resetDatasetInfoFiltersState } = useFilters('datasetInfo');
  const { resetFiltersState: resetUserListFiltersState } = useFilters('userList');
  const { resetFiltersState: resetShareRightsFiltersState } = useFilters('shareRights');
  const { resetFilterState: resetObligationsFilterState } = useApplyFilters('reportingObligations');
  const { resetFilterState: resetDeliveryDateFilterState } = useApplyFilters('changeDeliveryDate');

  const {
    obligation,
    setCheckedObligation,
    setObligation,
    setObligationToPrevious,
    setPreviousObligation,
    setToCheckedObligation
  } = useReportingObligations();

  const uniqDataProviders = uniq(map(dataflowState.data.datasets, 'dataProviderId'));

  const uniqRepresentatives = uniq(map(dataflowState.data.representatives, 'dataProviderId'));

  const isAdmin = userContext.hasPermission([config.permissions.roles.ADMIN.key]);

  const isSteward = userContext.hasContextAccessPermission(config.permissions.prefixes.DATAFLOW, dataflowState.id, [
    config.permissions.roles.STEWARD.key
  ]);

  const isCustodian = userContext.hasContextAccessPermission(config.permissions.prefixes.DATAFLOW, dataflowState.id, [
    config.permissions.roles.CUSTODIAN.key
  ]);
  const isDataCustodian = userContext.hasPermission([config.permissions.roles.CUSTODIAN.key]);

  const isLeadDesigner = isSteward || isCustodian;

  const rolesLoaded = dataflowState.userRoles.length > 0;

  const isStewardSupport = userContext.hasContextAccessPermission(config.permissions.prefixes.DATAFLOW, dataflowId, [
    config.permissions.roles.STEWARD_SUPPORT.key
  ]);

  const hasCustodianPermissions = isStewardSupport || isLeadDesigner;

  const isObserver = dataflowState.userRoles.some(userRole => userRole === config.permissions.roles.OBSERVER.key);

  const isDesign = dataflowState.status === config.dataflowStatus.DESIGN;

  const isInsideACountry =
    rolesLoaded && (!isNil(representativeId) || (uniqDataProviders.length === 1 && !isLeadDesigner && !isObserver));

  const isOpenStatus = dataflowState.status === config.dataflowStatus.OPEN;

  const isLeadReporter = userContext.hasContextAccessPermission(
    config.permissions.prefixes.DATAFLOW,
    dataflowState.id,
    [config.permissions.roles.LEAD_REPORTER.key]
  );

  const isReporter = userContext.hasContextAccessPermission(config.permissions.prefixes.DATAFLOW, dataflowState.id, [
    config.permissions.roles.REPORTER_READ.key,
    config.permissions.roles.REPORTER_WRITE.key
  ]);

  const isNationalCoordinator = userContext.hasContextAccessPermission(
    config.permissions.prefixes.NATIONAL_COORDINATOR,
    null,
    [config.permissions.roles.NATIONAL_COORDINATOR.key]
  );

  const isBusinessDataflow = TextUtils.areEquals(dataflowState.dataflowType, config.dataflowType.BUSINESS.value);

  const getCountry = () => {
    if (uniqDataProviders.length === 1) {
      return uniq(map(dataflowState.data.datasets, 'datasetSchemaName'));
    } else if (isNil(representativeId)) {
      return null;
    } else {
      return uniq(
        map(
          dataflowState.data?.datasets?.filter(d => d.dataProviderId?.toString() === representativeId),
          'datasetSchemaName'
        )
      );
    }
  };

  const country = getCountry();

  const isLeadReporterOfCountry =
    isLeadReporter &&
    isInsideACountry &&
    ((!isNil(representativeId) && uniqRepresentatives.includes(parseInt(representativeId))) ||
      (uniqDataProviders.length === 1 && uniqRepresentatives.includes(uniqDataProviders[0])));

  const isNationalCoordinatorOfCountry = isNationalCoordinator && isInsideACountry;

  const isReporterOfCountry = isReporter && isInsideACountry;

  const dataProviderId = isInsideACountry
    ? !isNil(representativeId)
      ? parseInt(representativeId)
      : uniqDataProviders[0]
    : null;

  const isReleased =
    !isNil(dataflowState.data.datasets) &&
    dataflowState.data.datasets.some(dataset => dataset.isReleased && dataset.dataProviderId === dataProviderId);

  useEffect(() => {
    if (!Number(dataflowId)) {
      window.location.href = '/dataflows/error/loadDataflowData';
    }
  }, []);

  const location = useLocation();

  // Reset preparation sets when navigating back to dataflow before provider is resolved
  useEffect(() => {
    const dataflowPath = getUrl(routes.DATAFLOW, { dataflowId }, true);

    if (location.pathname === dataflowPath && !dataProviderId) {
      setPreparationSetsList(null);
    }
  }, [location.pathname, dataflowId]);

  useEffect(() => {
    if (!dataProviderId || !dataflowState.data.bigData) return;

    getPreparationSets({ code });
  }, [dataProviderId, dataflowState.data.bigData, code]);

  const getPreparationSets = async ({ code, showPageLoader = true } = {}) => {
    try {
      showPageLoader && setIsPageLoading(true);
      const preparationList = await ManagePreparationSetsService.getPreparationSets({
        dataflowId,
        providerId: dataProviderId,
        code
      });
      setHasActiveLocks(!isEmpty(preparationList?.activeLocks));
      code && setSelectedPreparationSet(preparationList?.preparationDatasetList[0] ?? null);
      !code && setPreparationSetsList(preparationList?.preparationDatasetList);
      return preparationList;
    } catch (error) {
      console.error(error);
      notificationContext.add({ type: 'GET_PREPARATION_SETS_ERROR' }, true);
    } finally {
      showPageLoader && setIsPageLoading(false);
    }
  };

  useEffect(() => {
    if (dataflowState.dataCollectionDueDate) {
      dataflowDispatch({
        type: 'CHECK_SELECTED_DATE',
        payload: {
          isSameExpirationDate:
            new Date(dayjs(dataflowState?.data?.expirationDate).format('ddd MMM DD YYYY')).getTime() ===
            dataflowState.dataCollectionDueDate?.getTime()
        }
      });
    }
  }, [dataflowState.dataCollectionDueDate]);

  useBreadCrumbs({
    currentPage: CurrentPage.DATAFLOW,
    code,
    dataflowId,
    dataflowStateData: dataflowState.data,
    dataflowType: dataflowState.dataflowType,
    representativeId,
    selectedPreparationSet: dataflowState.selectedPreparationSet
  });

  useEffect(() => {
    if (!isNil(userContext.contextRoles)) onLoadPermission();
  }, [userContext, dataflowState.data]);

  useEffect(() => {
    if (dataflowState.hasCustodianPermissions) {
      if (isOpenStatus) {
        leftSideBarContext.addHelpSteps(DataflowDraftRequesterHelpConfig, 'dataflowRequesterDraftHelp');
      } else {
        leftSideBarContext.addHelpSteps(DataflowRequesterHelpConfig, 'dataflowRequesterDesignHelp');
      }
    } else {
      leftSideBarContext.addHelpSteps(DataflowReporterHelpConfig, 'dataflowReporterHelp');
    }
  }, [userContext, dataflowState]);

  useEffect(() => {
    if (notificationContext.hidden.some(notification => notification.key === 'EXPORT_USERS_BY_COUNTRY_FAILED_EVENT')) {
      setIsDownloadingUsers(false);
    }
  }, [notificationContext.hidden]);

  const hasCreatePreparationSetsNotification = list =>
    list?.some(
      notification =>
        [
          'PREPARATION_DATASET_CREATION_FAILED_EVENT',
          'PREPARATION_DATASET_CREATION_HAS_EMPTY_QUEUE_EVENT',
          'PREPARATION_DATASET_CREATION_COMPLETED_EVENT'
        ].includes(notification.key) && notification?.content?.providerId === dataProviderId
    );

  useEffect(() => {
    if (hasCreatePreparationSetsNotification(notificationContext.toShow)) {
      setIsCreatingPreparationSets(false);
      getPreparationSets();
    }
  }, [notificationContext.toShow]);

  const exportImportMenuItems = [
    {
      command: () => onExportLeadReportersTemplate(),
      disabled: isEmpty(dataflowState.dataProviderSelected),
      icon: 'download',
      label: resourcesContext.messages['exportLeadReportersTemplate'],
      tooltip: `${resourcesContext.messages['exportLeadReportersTemplateTooltip']} ${dataflowState.dataProviderSelected?.label}`
    },
    {
      command: () => onExportLeadReporters(),
      icon: 'download',
      label: resourcesContext.messages['exportLeadReporters'],
      tooltip: resourcesContext.messages['exportLeadReportersTooltip']
    },
    {
      command: () => manageDialogs('isImportLeadReportersVisible', true),
      disabled: isEmpty(dataflowState.dataProviderSelected),
      icon: 'upload',
      label: resourcesContext.messages['importLeadReporters'],
      tooltip: resourcesContext.messages['importLeadReportersTooltip']
    },
    {
      command: () => manageDialogs('isImportAndReplaceLeadReportersVisible', true),
      disabled: isEmpty(dataflowState.dataProviderSelected),
      icon: 'upload',
      label: resourcesContext.messages['importAndReplaceLeadReporters'],
      tooltip: resourcesContext.messages['importAndReplaceLeadReportersTooltip']
    }
  ];

  const manageDialogs = (dialog, value, secondDialog, secondValue) => {
    dataflowDispatch({
      type: 'MANAGE_DIALOGS',
      payload: { dialog, value, secondDialog, secondValue, deleteInput: '' }
    });
  };

  const getLeftSidebarButtonsVisibility = () => {
    if (isEmpty(dataflowState.data)) {
      return {
        apiKeyBtn: false,
        datasetsInfoBtn: false,
        editBtn: false,
        editBusinessBtn: false,
        exportBtn: false,
        manageReportersBtn: false,
        manageRequestersBtn: false,
        propertiesBtn: false,
        releaseableBtn: false,
        restrictFromPublicBtn: false,
        showPublicInfoBtn: false,
        usersListBtn: false,
        automaticDeleteBtn: false
      };
    }

    return {
      apiKeyBtn: (isLeadDesigner && !(isAdmin && (!isCustodian || !isDataCustodian))) || isLeadReporterOfCountry,
      datasetsInfoBtn: isAdmin || isDataCustodian,
      editBtn: !isBusinessDataflow && (isLeadDesigner || isAdmin),
      editBusinessBtn: isBusinessDataflow && (isLeadDesigner || isAdmin),
      exportBtn: isLeadDesigner && dataflowState.designDatasetSchemas.length > 0,
      manageReportersBtn: isLeadReporterOfCountry,
      manageRequestersBtn: isAdmin || (isBusinessDataflow && isSteward) || (!isBusinessDataflow && isLeadDesigner),
      propertiesBtn: true,
      releaseableBtn: !isDesign && (isLeadDesigner || isAdmin),
      restrictFromPublicBtn:
        isLeadReporterOfCountry && dataflowState.showPublicInfo && isReleased && !isBusinessDataflow,
      showPublicInfoBtn: !isDesign && (isLeadDesigner || isAdmin),
      usersListBtn:
        hasCustodianPermissions ||
        isLeadReporterOfCountry ||
        isNationalCoordinatorOfCountry ||
        isReporterOfCountry ||
        isObserver,
      automaticDeleteBtn: !isDesign && isLeadDesigner && dataflowState.data.manualAcceptance
    };
  };

  useLeftSideBar(dataflowState, dataProviderId, getLeftSidebarButtonsVisibility, manageDialogs, representativeId);

  useEffect(() => {
    if (!isEmpty(dataflowState.data.representatives)) {
      const representativesNoDatasets = dataflowState.data.representatives.filter(
        representative => !representative.hasDatasets
      );
      const representativesHasLeadReporters = dataflowState.data.representatives.filter(
        representative => representative.leadReporters.length > 0
      );
      setHasRepresentativesWithoutDatasets(!isEmpty(representativesNoDatasets));
      setFormHasLeadReporters(!isEmpty(representativesHasLeadReporters));
    }
  }, [dataflowState.data.representatives]);

  useEffect(() => {
    setIsPageLoading(true);
    onLoadReportingDataflow();
    onLoadSchemasValidations();
  }, [dataflowId, dataflowState.isDataUpdated, representativeId]);

  const checkRestrictFromPublic = (
    <div style={{ float: 'left', marginTop: '5px' }}>
      <Checkbox
        checked={dataflowState.restrictFromPublic}
        id="restrict_from_public_checkbox"
        inputId="restrict_from_public_checkbox"
        onChange={() => setRestrictFromPublic(!dataflowState.restrictFromPublic)}
        role="checkbox"
      />
      <label
        className={styles.restrictFromPublic}
        onClick={() => setRestrictFromPublic(!dataflowState.restrictFromPublic)}
        style={{ cursor: 'pointer', fontWeight: 'bold' }}>
        {resourcesContext.messages['restrictFromPublicCheckboxLabel']}
      </label>
    </div>
  );

  const handleRedirect = target => navigate(target);

  const setRightPermissionsChange = isRightPermissionsChanged => {
    dataflowDispatch({
      type: 'SET_IS_RIGHT_PERMISSIONS_CHANGED',
      payload: { isRightPermissionsChanged }
    });
  };

  const setIsCreatingPreparationSets = isCreating => {
    dataflowDispatch({
      type: 'SET_IS_CREATING_PREPARATION_SETS',
      payload: { isCreating }
    });
  };

  const setPreparationSetsList = list => {
    dataflowDispatch({
      type: 'SET_PREPARATION_SETS_LIST',
      payload: { preparationSetsList: list }
    });
  };

  const setHasActiveLocks = hasLocks => {
    dataflowDispatch({
      type: 'SET_HAS_ACTIVE_LOCKS',
      payload: { hasLocks }
    });
  };

  const setSelectedPreparationSet = set => {
    dataflowDispatch({
      type: 'SET_SELECTED_SET',
      payload: set
    });
  };

  const setHasReporters = hasReporters => {
    dataflowDispatch({
      type: 'SET_HAS_REPORTERS',
      payload: { hasReporters }
    });
  };

  const setDataCollectionDueDate = dueDate => {
    dataflowDispatch({
      type: 'SET_DUE_DATE',
      payload: { dueDate }
    });
  };

  const setIsUserRightManagementDialogVisible = isVisible => {
    manageDialogs('isUserRightManagementDialogVisible', isVisible);
  };

  const renderValidateReportersButton = usersType => {
    if (usersType === usersTypes.REPORTERS) {
      return (
        <Button
          className={`${styles.buttonLeft} p-button-secondary p-button-animated-blink ${
            dataflowState.isUpdatingPermissions || !dataflowState.hasReporters ? 'p-button-animated-spin' : ''
          }`}
          disabled={dataflowState.isUpdatingPermissions || !dataflowState.hasReporters}
          icon={dataflowState.isUpdatingPermissions ? 'spinnerAnimate' : 'refresh'}
          label={resourcesContext.messages['updateUsersPermissionsButton']}
          onClick={() => manageDialogs('isValidateReportersDialogVisible', true)}
        />
      );
    }
  };

  const shareRightsFooterDialogFooter = usersType => {
    const renderAddButtonShareRights = () => {
      const isAddButtonHidden = isBusinessDataflow && usersType === usersTypes.REQUESTERS && !isAdmin && !isSteward;

      if (!isAddButtonHidden) {
        return (
          <Button
            className={`${styles.buttonLeft} p-button-animated-blink`}
            icon="plus"
            label={resourcesContext.messages['add']}
            onClick={() => manageDialogs('isUserRightManagementDialogVisible', true)}
          />
        );
      }
    };

    return (
      <div className={styles.buttonsRolesFooter}>
        {renderAddButtonShareRights()}
        {renderValidateReportersButton(usersType)}
        <Button
          className={`p-button-secondary p-button-animated-blink`}
          icon="cancel"
          label={resourcesContext.messages['close']}
          onClick={() => {
            resetShareRightsFiltersState();
            manageDialogs(`isManage${usersType}DialogVisible`, false);
            if (dataflowState.isRightPermissionsChanged) {
              onLoadReportingDataflow();
              setIsPageLoading(true);
              onRefreshToken();
            }
          }}
        />
      </div>
    );
  };

  const setDataProviderSelected = value => dataflowDispatch({ type: 'SET_DATA_PROVIDER_SELECTED', payload: value });

  const setFormHasLeadReporters = value =>
    dataflowDispatch({ type: 'SET_FORM_HAS_LEAD_REPORTERS', payload: { formHasLeadReporters: value } });

  const setHasRepresentativesWithoutDatasets = value =>
    dataflowDispatch({
      type: 'SET_HAS_REPRESENTATIVES_WITHOUT_DATASETS',
      payload: { hasRepresentativesWithoutDatasets: value }
    });

  const setIsCopyDataCollectionToEUDatasetLoading = value =>
    dataflowDispatch({ type: 'SET_IS_COPY_DATA_COLLECTION_TO_EU_DATASET_LOADING', payload: { isLoading: value } });

  const setIsExportEUDatasetLoading = value =>
    dataflowDispatch({ type: 'SET_IS_EXPORT_EU_DATASET', payload: { isExportEUDatasetLoading: value } });

  const setIsReleaseable = isReleasable =>
    dataflowDispatch({ type: 'SET_IS_RELEASABLE', payload: { isReleasable: isReleasable } });

  const setIsDataUpdated = () => dataflowDispatch({ type: 'SET_IS_DATA_UPDATED' });

  const setIsPageLoading = isPageLoading =>
    dataflowDispatch({ type: 'SET_IS_PAGE_LOADING', payload: { isPageLoading } });

  const setUpdatedDatasetSchema = updatedData =>
    dataflowDispatch({ type: 'SET_UPDATED_DATASET_SCHEMA', payload: { updatedData } });

  const setIsReceiptLoading = isReceiptLoading =>
    dataflowDispatch({ type: 'SET_IS_RECEIPT_LOADING', payload: { isReceiptLoading } });

  const setIsReceiptOutdated = isReceiptOutdated =>
    dataflowDispatch({ type: 'SET_IS_RECEIPT_OUTDATED', payload: { isReceiptOutdated } });

  const setIsShowPublicInfoUpdating = isShowPublicInfoUpdating =>
    dataflowDispatch({ type: 'SHOW_PUBLIC_INFO_IS_UPDATING', payload: { isShowPublicInfoUpdating } });

  const setRepresentative = representative => dataflowDispatch({ type: 'SET_REPRESENTATIVE', payload: representative });

  const setRestrictFromPublic = restrictFromPublicValue =>
    dataflowDispatch({ type: 'SET_RESTRICT_FROM_PUBLIC', payload: restrictFromPublicValue });

  const setRestrictFromPublicIsUpdating = (value, dataProviderId) =>
    dataflowDispatch({
      type: 'RESTRICT_FROM_PUBLIC_IS_UPDATING',
      payload: { value: value, dataProviderId: dataProviderId }
    });

  const setIsUpdatingPermissions = isUpdatingPermissions =>
    dataflowDispatch({ type: 'SET_IS_UPDATING_PERMISSIONS', payload: { isUpdatingPermissions } });

  const setIsDeletingAllReporters = isDeletingAllReporters =>
    dataflowDispatch({ type: 'SET_IS_DELETING_ALL_REPORTERS', payload: { isDeletingAllReporters } });

  const setAllReportersDeleted = allReportersDeleted =>
    dataflowDispatch({ type: 'SET_ALL_REPORTERS_DELETED', payload: { allReportersDeleted } });

  const setAutomaticReportingDeletion = isAutomaticReportingDeletion =>
    dataflowDispatch({ type: 'SET_AUTOMATIC_REPORTING_DELETION', payload: { isAutomaticReportingDeletion } });

  useCheckNotifications(
    [
      'VALIDATE_LEAD_REPORTERS_COMPLETED_EVENT',
      'VALIDATE_LEAD_REPORTERS_FAILED_EVENT',
      'VALIDATE_REPORTERS_COMPLETED_EVENT',
      'VALIDATE_REPORTERS_FAILED_EVENT'
    ],
    setIsUpdatingPermissions,
    false
  );

  const onCleanUpReceipt = () =>
    dataflowDispatch({ type: 'ON_CLEAN_UP_RECEIPT', payload: { isReceiptLoading: false, isReceiptOutdated: false } });

  const onEditDataflow = (newName, newDescription) => {
    dataflowDispatch({
      type: 'ON_EDIT_DATA',
      payload: {
        name: newName,
        description: newDescription,
        isCitizenScienceDataflowDialogVisible: false,
        isReportingDataflowDialogVisible: false,
        isExportDialogVisible: false
      }
    });
    onLoadReportingDataflow();
  };

  const onUpdateAddUserText = async note => {
    try {
      setIsUpdatingUserText(true);
      await DatasetService.updateAddUserText(dataflowState.id, note);
    } catch (error) {
      console.error('DatasetDesigner - onUpdateDescription.', error);
    } finally {
      setIsUpdatingUserText(false);
    }
  };

  const onCreatePreparationSets = async () => {
    setIsCreatingPreparationSets(true);
    try {
      await ManagePreparationSetsService.createPreparationSets({
        dataflowId: dataflowState.id,
        providerId: dataProviderId
      });
    } catch (error) {
      console.error('Dataflow - onCreatePreparationSets.', error);
    }
  };

  const resetObligations = () => {
    setCheckedObligation({ id: dataflowState.obligations.obligationId, title: dataflowState.obligations.title });
    setObligation({ id: dataflowState.obligations.obligationId, title: dataflowState.obligations.title });
    setPreviousObligation({ id: dataflowState.obligations.obligationId, title: dataflowState.obligations.title });
  };

  const onExportLeadReporters = async () => {
    try {
      const { data } = await RepresentativeService.exportFile(dataflowId);
      if (!isNil(data)) {
        DownloadFile(
          data,
          `${TextUtils.ellipsis(dataflowState.name, config.notifications.STRING_LENGTH_MAX)}_Lead_Reporters.csv`
        );
      }
    } catch (error) {
      console.error('Dataflow - onExportLeadReporters.', error);
      notificationContext.add({ type: 'EXPORT_DATAFLOW_LEAD_REPORTERS_FAILED_EVENT' }, true);
    }
  };

  const onExportLeadReportersTemplate = async () => {
    try {
      const { data } = await RepresentativeService.exportTemplateFile(
        dataflowState.dataProviderSelected?.dataProviderGroupId
      );
      if (!isNil(data)) {
        DownloadFile(data, `GroupId_${dataflowState.dataProviderSelected?.dataProviderGroupId}_Template.csv`);
      }
    } catch (error) {
      console.error('Dataflow - onExportLeadReportersTemplate.', error);
      notificationContext.add({ type: 'EXPORT_DATAFLOW_LEAD_REPORTERS_TEMPLATE_FAILED_EVENT' }, true);
    }
  };

  const onConfirmValidateReporters = async () => {
    manageDialogs('isValidateReportersDialogVisible', false);
    setIsUpdatingPermissions(true);

    try {
      await UserRightService.validateReporters(dataflowId, dataProviderId);
    } catch (error) {
      console.error('Dataflow - onConfirmReassign.', error);
      notificationContext.add({ type: 'VALIDATE_REPORTERS_FAILED_EVENT' }, true);
      setIsUpdatingPermissions(false);
    }
  };

  const onConfirmValidateLeadReporters = async () => {
    manageDialogs('isValidateLeadReportersDialogVisible', false);
    setIsUpdatingPermissions(true);

    try {
      await RepresentativeService.validateLeadReporters(dataflowId);
    } catch (error) {
      console.error('Dataflow - onConfirmValidateLeadReporters.', error);
      notificationContext.add({ type: 'VALIDATE_LEAD_REPORTERS_FAILED_EVENT' }, true);
      setIsUpdatingPermissions(false);
    }
  };

  const onConfirmDeleteAllLeadReporters = async () => {
    manageDialogs('isDeleteAllLeadReportersDialogVisible', false);
    setAllReportersDeleted(false);
    setIsDeletingAllReporters(true);
    try {
      await RepresentativeService.deleteAllLeadReporters(dataflowId);
      setAllReportersDeleted(true);
      setIsDeletingAllReporters(false);
    } catch (error) {
      console.error('Dataflow - onDeleteAllLeadReporters.', error);
      notificationContext.add({ type: 'DELETE_ALL_LEAD_REPORTERS_ERROR' }, true);
    }
  };

  const onUpdateSoftDelete = deleted => {
    dataflowDispatch({ type: 'ON_UPDATE_SOFT_DELETE', payload: deleted });
  };

  const manageRoleDialogFooter = (
    <Fragment>
      <Button
        className={`${styles.buttonLeft} p-button-secondary ${
          !isEmpty(dataflowState.dataProviderSelected) ? 'p-button-animated-blink' : ''
        }`}
        disabled={isEmpty(dataflowState.dataProviderSelected)}
        icon="sortAlt"
        id="buttonExportImport"
        label={resourcesContext.messages['exportImport']}
        onClick={event => {
          exportImportMenuRef.current.show(event);
        }}
      />
      <Menu
        className={styles.exportImportMenu}
        id="exportImportMenu"
        model={exportImportMenuItems}
        popup={true}
        ref={exportImportMenuRef}
      />
      <Button
        className={`${styles.buttonLeft} p-button-secondary ${
          !isEmpty(dataflowState.dataProviderSelected) ? 'p-button-animated-blink' : ''
        } ${dataflowState.isUpdatingPermissions ? 'p-button-animated-spin' : ''}`}
        disabled={dataflowState.isUpdatingPermissions || isEmpty(dataflowState.dataProviderSelected)}
        icon={dataflowState.isUpdatingPermissions ? 'spinnerAnimate' : 'refresh'}
        label={resourcesContext.messages['updateUsersPermissionsButton']}
        onClick={() => manageDialogs('isValidateLeadReportersDialogVisible', true)}
      />
      <Button
        className="p-button-animated-blink"
        disabled={
          isOpenStatus || dataflowState.isDeleteAllLeadReportersDialogVisible || dataflowState.isDeletingAllReporters
        }
        icon={dataflowState.isDeletingAllReporters ? 'spinnerAnimate' : 'trash'}
        label={resourcesContext.messages['deleteAllLeadReportersButton']}
        onClick={() => manageDialogs('isDeleteAllLeadReportersDialogVisible', true)}
        tooltip={isOpenStatus ? resourcesContext.messages['deleteAllLeadReportersButtonTooltip'] : ''}
        tooltipOptions={{ position: 'top' }}
      />
      <Button
        className="p-button-secondary p-button-animated-blink p-button-right-aligned"
        icon="cancel"
        label={resourcesContext.messages['close']}
        onClick={() => {
          manageDialogs('isManageRolesDialogVisible', false);
          onLoadReportingDataflow();
          resetManageLeadReportersState();
        }}
      />
    </Fragment>
  );

  const renderDialogFooterCloseBtn = modalType => (
    <Button
      className="p-button-secondary p-button-animated-blink"
      icon="cancel"
      label={resourcesContext.messages['close']}
      onClick={() => {
        manageDialogs(modalType, false);
        resetDatasetInfoFiltersState();
        resetUserListFiltersState();
      }}
    />
  );

  const onDownloadUsersByCountry = async () => {
    setIsDownloadingUsers(true);

    try {
      if (dataProviderId === null) {
        await DataflowService.generateUsersByCountryFile(dataflowId, undefined);
      } else {
        await DataflowService.generateUsersByCountryFile(dataflowId, dataProviderId);
      }

      notificationContext.add({ type: 'DOWNLOAD_USERS_BY_COUNTRY_START' });
    } catch (error) {
      console.error('Dataflow - onDownloadUsersByCountry.', error);
      if (error.response?.status === 400) {
        notificationContext.add({ type: 'DOWNLOAD_FILE_BAD_REQUEST_ERROR' }, true);
      } else {
        notificationContext.add({ type: 'GENERATE_USERS_LIST_FILE_ERROR' }, true);
      }
      setIsDownloadingUsers(false);
    }
  };

  useCheckNotifications(
    ['AUTOMATICALLY_DOWNLOAD_USERS_LIST_FILE', 'DOWNLOAD_USERS_LIST_FILE_ERROR', 'DOWNLOAD_FILE_BAD_REQUEST_ERROR'],
    setIsDownloadingUsers,
    false
  );

  function setIsDownloadingUsers(isDownloadingUsers) {
    dataflowDispatch({ type: 'SET_IS_DOWNLOADING_USERS', payload: isDownloadingUsers });
  }

  const renderUserListDialogFooter = () => (
    <div className={styles.buttonsRolesFooter}>
      <Button
        className={`p-button-secondary p-button-animated-blink ${styles.buttonLeft}`}
        disabled={dataflowState.isDownloadingUsers}
        icon={dataflowState.isDownloadingUsers ? 'spinnerAnimate' : 'export'}
        label={resourcesContext.messages['downloadUsersListButtonLabel']}
        onClick={() => onDownloadUsersByCountry()}
      />
      <Button
        className={`p-button-secondary p-button-animated-blink ${styles.closeButton}`}
        icon="cancel"
        label={resourcesContext.messages['close']}
        onClick={() => manageDialogs('isUserListVisible', false)}
      />
    </div>
  );

  const getCurrentDatasetId = () => {
    if (isEmpty(dataflowState.data)) {
      return null;
    }

    return first(
      dataflowState.data.datasets
        .filter(dataset => dataset.dataProviderId === parseInt(representativeId))
        .map(dataset => dataset.datasetId)
    );
  };

  const onLoadPermission = () => {
    const currentDatasetId = getCurrentDatasetId();

    const hasWritePermissions = userContext.hasPermission(
      [config.permissions.roles.LEAD_REPORTER.key],
      `${config.permissions.prefixes.DATAFLOW}${dataflowId}`
    );

    const entity =
      isNil(representativeId) || representativeId !== 0
        ? `${config.permissions.prefixes.DATAFLOW}${dataflowId}`
        : `${config.permissions.prefixes.DATASET}${currentDatasetId}`;

    const userRoles = userContext.getUserRole(entity);

    dataflowDispatch({
      type: 'LOAD_PERMISSIONS',
      payload: {
        hasWritePermissions,
        hasCustodianPermissions,
        isNationalCoordinator,
        isObserver,
        isAdmin,
        userRoles
      }
    });
  };

  const onLoadReportingDataflow = async () => {
    try {
      const dataflow = await DataflowService.get(dataflowId);

      if (dataflow.type === 'REFERENCE') {
        navigate(getUrl(routes.REFERENCE_DATAFLOW, { referenceDataflowId: dataflowId }, true));
      }

      let icebergTables, isEditingEnabled;

      dataProviderId &&
        (dataflow.bigData
          ? (icebergTables = await DataflowService.getIcebergTables({ dataflowId, providerId: dataProviderId }))
          : (isEditingEnabled = await DataflowService.getEditStatus({ dataflowId, providerId: dataProviderId })));

      dataflowDispatch({ type: 'SET_IS_FETCHING_DATA', payload: { isFetchingData: false } });
      dataflowDispatch({
        type: 'INITIAL_LOAD',
        payload: {
          anySchemaAvailableInPublic: dataflow.anySchemaAvailableInPublic,
          bigData: dataflow.bigData,
          data: dataflow,
          dataflowType: dataflow.type,
          dataProviderGroup: {
            dataProviderGroupId: dataflow.dataProviderGroupId,
            label: dataflow.dataProviderGroupName
          },
          description: dataflow.description,
          hasEnableEditingDatasets: dataflow.bigData ? !isEmpty(icebergTables?.data) : isEditingEnabled?.data,
          isAutomaticReportingDeletion: dataflow.isAutomaticReportingDeletion,
          isReleasable: dataflow.isReleasable,
          name: dataflow.name,
          obligations: dataflow.obligation,
          officialReporting: dataflow.officialReporting,
          useViews: dataflow.useViews,
          preparationEnabled: dataflow.preparationEnabled,
          showPublicInfo: dataflow.showPublicInfo,
          status: dataflow.status
        }
      });

      setCheckedObligation({ id: dataflow.obligation.obligationId, title: dataflow.obligation.title });
      setObligation({ id: dataflow.obligation.obligationId, title: dataflow.obligation.title });
      setPreviousObligation({ id: dataflow.obligation.obligationId, title: dataflow.obligation.title });

      if (!isEmpty(dataflow.designDatasets)) {
        dataflow.designDatasets.forEach((schema, idx) => {
          schema.index = idx;
        });

        dataflowDispatch({
          type: 'SET_DESIGN_DATASET_SCHEMAS',
          payload: { designDatasets: dataflow.designDatasets }
        });

        const datasetSchemaInfo = [];
        dataflow.designDatasets.forEach(schema => {
          datasetSchemaInfo.push({ schemaName: schema.datasetSchemaName, schemaIndex: schema.index });
        });

        setUpdatedDatasetSchema(datasetSchemaInfo);
      } else {
        dataflowDispatch({ type: 'SET_DESIGN_DATASET_SCHEMAS', payload: { designDatasets: [] } });
      }

      if (!isNil(dataProviderId)) {
        dataflowDispatch({ type: 'SET_DATA_PROVIDER_ID', payload: { id: dataProviderId } });
      }

      if (representativeId) {
        if (!isEmpty(dataflow.representatives) && !isEmpty(dataflow.datasets)) {
          const isReceiptOutdated = dataflow.representatives
            .filter(representative => representative.dataProviderId === parseInt(representativeId))
            .map(representative => representative.isReceiptOutdated);

          if (isReceiptOutdated.length === 1) {
            setIsReceiptOutdated(isReceiptOutdated[0]);
          }
        }

        if (!isEmpty(dataflow.representatives)) {
          const representative = dataflow.representatives.find(
            representative => representative.dataProviderId === parseInt(representativeId)
          );

          if (!isEmpty(representative)) {
            setRepresentativeAndRestrictFromPublic(representative, representative.restrictFromPublic);
          }
        }
      } else {
        if (!isEmpty(dataflow.representatives)) {
          const isReceiptOutdated = dataflow.representatives.map(representative => representative.isReceiptOutdated);

          if (isReceiptOutdated.length === 1) {
            setIsReceiptOutdated(isReceiptOutdated[0]);
          }

          if (isLeadReporter) {
            const representative = dataflow.representatives[0];
            if (!isEmpty(representative)) {
              setRepresentativeAndRestrictFromPublic(representative, representative.restrictFromPublic);
            }
          }
        }
      }
    } catch (error) {
      console.error('Dataflow - onLoadReportingDataflow.', error);
      notificationContext.add({ type: 'LOAD_DATAFLOW_DATA_ERROR' }, true);
      navigate(getUrl(routes.DATAFLOWS));
    } finally {
      setIsPageLoading(false);
      setIsShowPublicInfoUpdating(false);
    }
  };

  const onUploadLeadReporters = event => {
    manageDialogs('isImportLeadReportersVisible', false);
    try {
      if (!isNil(event.xhr) && !isNil(event.xhr.response)) {
        DownloadFile(
          event.xhr.response,
          `${TextUtils.ellipsis(dataflowState.name, config.notifications.STRING_LENGTH_MAX)}_Results.csv`
        );
        dataflowDispatch({ type: 'SET_REPRESENTATIVES_IMPORT', payload: true });
      }
    } catch (error) {
      console.error('Dataflow - onUploadLeadReporters.', error);
      notificationContext.add({ type: 'IMPORT_DATAFLOW_LEAD_REPORTERS_FAILED_EVENT' }, true);
    }
  };

  const onUploadAndReplaceLeadReporters = event => {
    manageDialogs('isImportAndReplaceLeadReportersVisible', false);
    try {
      if (!isNil(event.xhr) && !isNil(event.xhr.response)) {
        DownloadFile(
          event.xhr.response,
          `${TextUtils.ellipsis(dataflowState.name, config.notifications.STRING_LENGTH_MAX)}_Results.csv`
        );
        dataflowDispatch({ type: 'SET_REPRESENTATIVES_IMPORT', payload: true });
      }
    } catch (error) {
      console.error('Dataflow - onUploadAndReplaceLeadReporters.', error);
      notificationContext.add({ type: 'IMPORT_DATAFLOW_LEAD_REPORTERS_FAILED_EVENT' }, true);
    }
  };

  const setIsReleasingDatasetsProviderId = isReleasingDatasetValue => {
    const [notification] = notificationContext.all.filter(
      notification =>
        notification.key === 'RELEASE_FAILED_EVENT' ||
        notification.key === 'RELEASE_BLOCKED_EVENT' ||
        notification.key === 'RELEASE_BLOCKERS_FAILED_EVENT' ||
        notification.key === 'ADD_DATASET_SNAPSHOT_FAILED_EVENT' ||
        notification.key === 'RELEASE_FAILED_ICEBERG_EXISTS_EVENT' ||
        notification.key === 'RELEASE_FAILED_DATASET_LOCKED_FOR_EDITING_EXISTS_EVENT'
    );

    dataflowState.data.datasets.forEach(dataset => {
      if (dataset.dataProviderId === notification.content.providerId) {
        dataset.isReleasing = isReleasingDatasetValue;
      }
    });
  };

  const goToDataflowsPage = () => navigate(getUrl(routes.DATAFLOWS));

  useCheckNotifications(['RELEASE_COMPLETED_EVENT', 'RELEASE_PROVIDER_COMPLETED_EVENT'], onLoadReportingDataflow);
  useCheckNotifications(['DELETE_DATAFLOW_COMPLETED_EVENT'], goToDataflowsPage);

  useEffect(() => {
    const hasSilentReleaseEvent = notificationContext.hidden.some(
      ({ key }) => key === 'SILENT_RELEASE_COMPLETED_EVENT' || key === 'SILENT_RELEASE_FAILED_EVENT'
    );
    if (hasSilentReleaseEvent) {
      onLoadReportingDataflow();
    }
  }, [notificationContext.hidden]);

  useCheckNotifications(
    [
      'RELEASE_FAILED_EVENT',
      'RELEASE_BLOCKED_EVENT',
      'RELEASE_BLOCKERS_FAILED_EVENT',
      'ADD_DATASET_SNAPSHOT_FAILED_EVENT',
      'RELEASE_FAILED_ICEBERG_EXISTS_EVENT',
      'RELEASE_FAILED_DATASET_LOCKED_FOR_EDITING_EXISTS_EVENT'
    ],
    setIsReleasingDatasetsProviderId,
    false
  );

  useCheckNotifications(['RELEASE_FAILED_ICEBERG_EXISTS_EVENT'], () => {
    setIsReleaseable(false);
  });

  const onLoadSchemasValidations = async () => {
    const validationResult = await DataflowService.getSchemasValidation(dataflowId);
    dataflowDispatch({ type: 'SET_IS_DATA_SCHEMA_CORRECT', payload: { validationResult: validationResult.data } });
  };

  const onSaveName = async (value, index) => {
    try {
      await DatasetService.updateDatasetNameDesign(
        dataflowState.designDatasetSchemas[index].datasetId,
        encodeURIComponent(value)
      );
      const updatedTitles = [...dataflowState.updatedDatasetSchema];
      updatedTitles[index].schemaName = value;
      setUpdatedDatasetSchema(updatedTitles);
    } catch (error) {
      console.error('Dataflow - onSaveName.', error);
      if (error?.response?.status === 400) {
        notificationContext.add(
          { type: 'DATASET_SCHEMA_CREATION_ERROR_INVALID_NAME', content: { customContent: { schemaName: value } } },
          true
        );
      }
    }
  };

  const onShowManageReportersDialog = () => manageDialogs('isManageRolesDialogVisible', true);

  const onOpenReleaseConfirmDialog = () => {
    manageDialogs('isReleaseDialogVisible', true);
  };

  const onOpenSilentReleaseConfirmDialog = () => {
    manageDialogs('isReleaseSilentDialogVisible', true);
  };

  const onShowManagePreparationSetsDialog = visible => {
    manageDialogs('isManagePreparationSetsDialogVisible', visible);
  };

  const onConfirmExport = async () => {
    try {
      dataflowDispatch({ type: 'SET_IS_EXPORTING', payload: true });
      const { data } = await DataflowService.exportSchemas(dataflowId);
      if (!isNil(data)) {
        DownloadFile(data, `${dataflowState.data.name}_${new Date(Date.now()).toDateString().replace(' ', '_')}.zip`);
      }
    } catch (error) {
      console.error('Dataflow - onConfirmExport.', error);
      notificationContext.add({ type: 'EXPORT_DATASET_SCHEMA_FAILED_EVENT' }, true);
    } finally {
      manageDialogs('isExportDialogVisible', false);
      dataflowDispatch({ type: 'SET_IS_EXPORTING', payload: false });
    }
  };

  const onConfirmRelease = async (isSilent = false) => {
    try {
      if (!isSilent) {
        notificationContext.add({ type: 'RELEASE_START_EVENT' });
      }

      if (isSilent) {
        await SnapshotService.silentRelease(dataflowId, dataProviderId, dataflowState.restrictFromPublic);
      } else {
        await SnapshotService.release(dataflowId, dataProviderId, dataflowState.restrictFromPublic);
      }
      dataflowState.data.datasets
        .filter(dataset => dataset.dataProviderId === dataProviderId)
        .forEach(dataset => (dataset.isReleasing = true));
    } catch (error) {
      if (!isSilent && error.response && error.response.status === 423) {
        notificationContext.add({ type: 'RELEASE_BLOCKED_EVENT' }, true);
      } else {
        console.error(`Dataflow - onConfirm${isSilent ? 'Silent' : ''}Release.`, error);
        const errorType = isSilent ? 'SILENT_RELEASE_FAILED_EVENT' : 'RELEASE_FAILED_EVENT';
        notificationContext.add({ type: errorType, content: {} }, true);
      }
    } finally {
      const dialogKey = isSilent ? 'isReleaseSilentDialogVisible' : 'isReleaseDialogVisible';
      manageDialogs(dialogKey, false);
    }
  };

  const onRefreshToken = async () => {
    try {
      const userObject = await UserService.refreshToken();
      userContext.onTokenRefresh(userObject);
    } catch (error) {
      console.error('Dataflow - onRefreshToken.', error);
      notificationContext.add({ key: 'TOKEN_REFRESH_ERROR', content: {} }, true);
      await UserService.logout();
      userContext.onLogout();
    }
  };

  const onDataCollectionIsCompleted = () => {
    onRefreshToken();
    setIsDataUpdated();
  };

  useCheckNotifications(
    ['COPY_DATASET_SCHEMA_COMPLETED_EVENT', 'IMPORT_DATASET_SCHEMA_COMPLETED_EVENT'],
    setIsDataUpdated
  );

  useCheckNotifications(['ADD_DATACOLLECTION_COMPLETED_EVENT'], onDataCollectionIsCompleted);

  useCheckNotifications(
    [
      'UPDATE_AUTOMATIC_REPORTING_DELETION_FAILED_EVENT',
      'UPDATE_RELEASABLE_FAILED_EVENT',
      'UPDATE_RESTRICT_FROM_PUBLIC_FAILED_EVENT',
      'UPDATE_PUBLIC_STATUS_FAILED_EVENT'
    ],
    setIsDataUpdated
  );

  const getImportExtensions = ['.csv'].join(', ').toLowerCase();

  const infoExtensionsTooltip = `${resourcesContext.messages['supportedFileExtensionsTooltip']} ${uniq(
    getImportExtensions.split(', ')
  ).join(', ')}`;

  const onHideObligationDialog = () => {
    manageDialogs('isReportingObligationsDialogVisible', false);
    resetObligationsFilterState();
    setObligationToPrevious();
  };

  const onConfirmDeliveryDateDialog = () => {
    manageDialogs('isDeliveryDateDialogVisible', false);
    resetDeliveryDateFilterState();
  };

  const onHideDeliveryDateDialog = () => {
    manageDialogs('isDeliveryDateDialogVisible', false);
    resetDeliveryDateFilterState();
    setDataCollectionDueDate(null);
  };

  const resetDeliveryDate = () => {
    setDataCollectionDueDate(null);
  };

  const renderObligationFooter = () => (
    <Fragment>
      <Button
        icon="check"
        label={resourcesContext.messages['ok']}
        onClick={() => {
          manageDialogs('isReportingObligationsDialogVisible', false);
          resetObligationsFilterState();
          setToCheckedObligation();
        }}
      />
      <Button
        className="p-button-secondary button-right-aligned p-button-animated-blink"
        icon="cancel"
        label={resourcesContext.messages['cancel']}
        onClick={() => {
          manageDialogs('isReportingObligationsDialogVisible', false);
          resetObligationsFilterState();
          setObligationToPrevious();
        }}
      />
    </Fragment>
  );

  const onConfirmRestrictFromPublic = async () => {
    manageDialogs('isRestrictFromPublicDialogVisible', false);
    try {
      const selectedDataProviderId = dataProviderId || dataflowState.representative.dataProviderId;
      setRestrictFromPublicIsUpdating(true, selectedDataProviderId);
      dataflowDispatch({ type: 'SET_IS_FETCHING_DATA', payload: { isFetchingData: true } });
      await RepresentativeService.updateRestrictFromPublic(
        dataflowId,
        selectedDataProviderId,
        dataflowState.restrictFromPublic
      );
      onLoadReportingDataflow();
    } catch (error) {
      console.error('Dataflow - onConfirmRestrictFromPublic.', error);
      notificationContext.add({ type: 'UPDATE_RESTRICT_FROM_PUBLIC_FAILED_EVENT', content: { dataflowId } }, true);
      setRestrictFromPublic(!dataflowState.restrictFromPublic);
    }
  };

  const onConfirmUpdateIsReleaseable = async () => {
    manageDialogs('isReleaseableDialogVisible', false);
    try {
      dataflowDispatch({
        type: 'SET_IS_FETCHING_DATA',
        payload: { isFetchingData: true }
      });
      await DataflowService.update(
        dataflowId,
        dataflowState.data.name,
        dataflowState.data.description,
        dataflowState.obligations.obligationId,
        dataflowState.isReleasable,
        dataflowState.showPublicInfo
      );
      onLoadReportingDataflow();
    } catch (error) {
      console.error('Dataflow - onConfirmUpdateIsReleaseable.', error);
      notificationContext.add({ type: 'UPDATE_RELEASABLE_FAILED_EVENT', content: { dataflowId } }, true);
    }
  };

  const onConfirmAutomaticReportingDeletion = async () => {
    manageDialogs('isAutomaticReportingDeletionDialogVisible', false);
    try {
      dataflowDispatch({
        type: 'SET_IS_FETCHING_DATA',
        payload: { isFetchingData: true }
      });
      await DataflowService.updateAutomaticDelete(dataflowId, dataflowState.isAutomaticReportingDeletion);
      onLoadReportingDataflow();
    } catch (error) {
      console.error('Dataflow - onConfirmAutomaticReportingDeletion.', error);
      notificationContext.add(
        { type: 'UPDATE_AUTOMATIC_REPORTING_DELETION_FAILED_EVENT', content: { dataflowId } },
        true
      );
    }
  };

  const onConfirmUpdateShowPublicInfo = async () => {
    manageDialogs('isShowPublicInfoDialogVisible', false);
    try {
      setIsShowPublicInfoUpdating(true);
      dataflowDispatch({ type: 'SET_IS_FETCHING_DATA', payload: { isFetchingData: true } });
      await DataflowService.update(
        dataflowId,
        dataflowState.data.name,
        dataflowState.data.description,
        dataflowState.obligations.obligationId,
        dataflowState.isReleasable,
        dataflowState.showPublicInfo,
        dataflowState.data.bigData,
        undefined
      );
      onLoadReportingDataflow();
    } catch (error) {
      console.error('Dataflow - onConfirmUpdateShowPublicInfo.', error);
      notificationContext.add({ type: 'UPDATE_PUBLIC_STATUS_FAILED_EVENT', content: { dataflowId } }, true);
    }
  };

  const onCloseIsReleaseableDialog = () => {
    manageDialogs('isReleaseableDialogVisible', false);
    if (dataflowState.data.isReleasable !== dataflowState.isReleasable) {
      dataflowDispatch({ type: 'SET_IS_RELEASABLE', payload: { isReleasable: dataflowState.data.isReleasable } });
    }
  };

  const onCloseIsShowPublicInfoDialog = () => {
    manageDialogs('isShowPublicInfoDialogVisible', false);
    if (dataflowState.data.showPublicInfo !== dataflowState.showPublicInfo) {
      dataflowDispatch({
        type: 'SET_SHOW_PUBLIC_INFO',
        payload: { showPublicInfo: dataflowState.data.showPublicInfo }
      });
    }
  };

  const onCloseAutomaticReportingDeletion = () => {
    manageDialogs('isAutomaticReportingDeletionDialogVisible', false);
    if (dataflowState.isAutomaticReportingDeletion) {
      dataflowDispatch({
        type: 'SET_AUTOMATIC_REPORTING_DELETION',
        payload: { isAutomaticReportingDeletion: dataflowState.data.isAutomaticReportingDeletion }
      });
    }
  };

  const reporterRoleOptions = [
    { label: config.permissions.roles.REPORTER_WRITE.label, role: config.permissions.roles.REPORTER_WRITE.key },
    { label: config.permissions.roles.REPORTER_READ.label, role: config.permissions.roles.REPORTER_READ.key }
  ];

  const requesterRoleOptionsOpenStatus = [
    { label: config.permissions.roles.STEWARD.label, role: config.permissions.roles.STEWARD.key },
    { label: config.permissions.roles.CUSTODIAN.label, role: config.permissions.roles.CUSTODIAN.key },
    { label: config.permissions.roles.STEWARD_SUPPORT.label, role: config.permissions.roles.STEWARD_SUPPORT.key },
    { label: config.permissions.roles.OBSERVER.label, role: config.permissions.roles.OBSERVER.key }
  ];

  const requesterRoleOptions = [
    ...requesterRoleOptionsOpenStatus,
    { label: config.permissions.roles.EDITOR_WRITE.label, role: config.permissions.roles.EDITOR_WRITE.key },
    { label: config.permissions.roles.EDITOR_READ.label, role: config.permissions.roles.EDITOR_READ.key }
  ];

  const setSelectedRepresentative = dataProviderId => {
    if (isEmpty(dataflowState.representative) || dataProviderId !== dataflowState.representative.dataProviderId) {
      const representative = dataflowState.data.representatives.find(
        representative => representative.dataProviderId === dataProviderId
      );

      if (!isEmpty(representative)) {
        setRepresentativeAndRestrictFromPublic(representative, representative.restrictFromPublic);
      }
    }
  };

  const setRepresentativeAndRestrictFromPublic = (representative, restrictFromPublicValue) => {
    setRepresentative(representative);
    setRestrictFromPublic(restrictFromPublicValue);
    setRestrictFromPublicIsUpdating(false, representative.dataProviderId);
  };

  const getBigButtonList = () => {
    if (isNil(representativeId)) {
      return (
        <BigButtonList
          bigData={dataflowState.data.bigData}
          className="dataflow-big-buttons-help-step"
          code={code}
          dataflowState={dataflowState}
          dataflowType={dataflowState.dataflowType}
          dataProviderId={dataProviderId}
          handleRedirect={handleRedirect}
          hasActiveLocks={dataflowState.hasActiveLocks}
          isCreatingPreparationSets={dataflowState.isCreatingPreparationSets}
          isLeadReporter={isLeadReporter}
          isLeadReporterOfCountry={isLeadReporterOfCountry}
          isUpdatingUserText={isUpdatingUserText}
          manageDialogs={manageDialogs}
          onCleanUpReceipt={onCleanUpReceipt}
          onCreatePreparationSets={onCreatePreparationSets}
          onOpenReleaseConfirmDialog={onOpenReleaseConfirmDialog}
          onSaveName={onSaveName}
          onShowManagePreparationSetsDialog={onShowManagePreparationSetsDialog}
          onShowManageReportersDialog={onShowManageReportersDialog}
          onUpdateAddUserText={onUpdateAddUserText}
          onUpdateData={setIsDataUpdated}
          preparationSetsList={dataflowState.preparationSetsList}
          setIsCopyDataCollectionToEUDatasetLoading={setIsCopyDataCollectionToEUDatasetLoading}
          setIsExportEUDatasetLoading={setIsExportEUDatasetLoading}
          setIsReceiptLoading={setIsReceiptLoading}
          setSelectedPreparationSet={setSelectedPreparationSet}
          setSelectedRepresentative={setSelectedRepresentative}
          setUpdatedDatasetSchema={setUpdatedDatasetSchema}
        />
      );
    } else {
      return (
        <BigButtonListRepresentative
          bigData={dataflowState.data.bigData}
          code={code}
          dataflowState={dataflowState}
          dataProviderId={dataProviderId}
          handleRedirect={handleRedirect}
          hasActiveLocks={dataflowState.hasActiveLocks}
          isAdmin={isAdmin}
          isCreatingPreparationSets={dataflowState.isCreatingPreparationSets}
          isCustodian={isCustodian}
          isLeadReporterOfCountry={isLeadReporterOfCountry}
          manageDialogs={manageDialogs}
          onCleanUpReceipt={onCleanUpReceipt}
          onCreatePreparationSets={onCreatePreparationSets}
          onOpenReleaseConfirmDialog={onOpenReleaseConfirmDialog}
          onOpenSilentReleaseConfirmDialog={onOpenSilentReleaseConfirmDialog}
          onShowManagePreparationSetsDialog={onShowManagePreparationSetsDialog}
          preparationSetsList={dataflowState.preparationSetsList}
          representativeId={representativeId}
          setIsReceiptLoading={setIsReceiptLoading}
          setSelectedPreparationSet={setSelectedPreparationSet}
        />
      );
    }
  };

  const layout = children => (
    <MainLayout leftSideBarConfig={{ hasCustodianPermissions: dataflowState.hasCustodianPermissions, buttons: [] }}>
      <div className="rep-container">{children}</div>
    </MainLayout>
  );

  if (dataflowState.isPageLoading || isNil(dataflowState.data)) return layout(<Spinner />);

  const getSubtitle = () => {
    let subtitle;

    if (isInsideACountry && !isNil(country) && country.length > 0) {
      subtitle = dataflowState.data.sncData
        ? dataflowState.data.bigData
          ? TextUtils.parseText(resourcesContext.messages['sncBigDataDataflowNamed'], {
              name: code ? dataflowState?.selectedPreparationSet?.datasetName || '' : dataflowState.data.name
            })
          : TextUtils.parseText(resourcesContext.messages['sncCitusDataflowNamed'], {
              name: code ? dataflowState?.selectedPreparationSet?.datasetName || '' : dataflowState.data.name
            })
        : dataflowState.data.bigData
        ? TextUtils.parseText(resourcesContext.messages['bigDataDataflowNamed'], {
            name: dataflowState.data.name
          })
        : dataflowState.data.name;
    } else {
      subtitle = dataflowState.data.sncData
        ? dataflowState.data.bigData
          ? resourcesContext.messages['sncBigDataNoName']
          : resourcesContext.messages['sncCitusNoName']
        : dataflowState.data.bigData
        ? resourcesContext.messages['bigDataDataflow']
        : resourcesContext.messages['dataflow'];
    }

    if (dataflowState.data.deleted) {
      const deletedAt = dayjs(dataflowState.data.deletedAt).format(userContext.userProps.dateFormat);
      subtitle += ` (${TextUtils.parseText(resourcesContext.messages['willBeDeleted'], { deletedAt })})`;
    }

    return subtitle;
  };

  const getTitle = () => {
    if (parseInt(representativeId) !== 0) {
      if (isInsideACountry && !isNil(country) && country.length > 0) {
        return `${resourcesContext.messages['dataflow']} - ${
          code ? dataflowState?.selectedPreparationSet?.datasetName || '' : country
        }`;
      } else {
        return dataflowState.data.name;
      }
    } else {
      return resourcesContext.messages['testDataset'];
    }
  };

  return layout(
    <div className="rep-row">
      <div className={`${styles.pageContent} rep-col-12 rep-col-sm-12`}>
        <Title icon="clone" iconSize="4rem" subtitle={getSubtitle()} title={getTitle()} />

        {getBigButtonList()}

        {dataflowState.isReleaseDialogVisible && (
          <ConfirmDialog
            footerAddon={dataflowState.anySchemaAvailableInPublic && !isBusinessDataflow && checkRestrictFromPublic}
            header={resourcesContext.messages['confirmReleaseHeader']}
            labelCancel={resourcesContext.messages['no']}
            labelConfirm={resourcesContext.messages['yes']}
            onConfirm={() => onConfirmRelease(false)}
            onHide={() => {
              manageDialogs('isReleaseDialogVisible', false);
              if (dataflowState.representative.restrictFromPublic !== dataflowState.restrictFromPublic) {
                setRestrictFromPublic(dataflowState.representative.restrictFromPublic);
              }
            }}
            visible={dataflowState.isReleaseDialogVisible}>
            {resourcesContext.messages['confirmReleaseQuestion']}
          </ConfirmDialog>
        )}

        {dataflowState.isReleaseSilentDialogVisible && (
          <ConfirmDialog
            footerAddon={dataflowState.anySchemaAvailableInPublic && !isBusinessDataflow && checkRestrictFromPublic}
            header={resourcesContext.messages['confirmReleaseHeader']}
            labelCancel={resourcesContext.messages['no']}
            labelConfirm={resourcesContext.messages['yes']}
            onConfirm={() => onConfirmRelease(true)}
            onHide={() => {
              manageDialogs('isReleaseSilentDialogVisible', false);
              if (dataflowState.representative.restrictFromPublic !== dataflowState.restrictFromPublic) {
                setRestrictFromPublic(dataflowState.representative.restrictFromPublic);
              }
            }}
            visible={dataflowState.isReleaseSilentDialogVisible}>
            {resourcesContext.messages['confirmSilentReleaseQuestion']}
          </ConfirmDialog>
        )}

        {dataflowState.isManagePreparationSetsDialogVisible && (
          <ManagePreparationSets
            dataflowId={dataflowId}
            isDialogVisible={dataflowState.isManagePreparationSetsDialogVisible}
            onCloseDialog={() => onShowManagePreparationSetsDialog(false)}
            onGetPreparationSetsList={getPreparationSets}
            preparationSetsList={dataflowState.preparationSetsList}
            providerId={dataProviderId}
          />
        )}

        {hasCustodianPermissions && dataflowState.isManageRolesDialogVisible && (
          <Dialog
            className="responsiveDialog"
            contentStyle={{ maxHeight: '60vh' }}
            footer={manageRoleDialogFooter}
            header={resourcesContext.messages['manageRolesDialogTitle']}
            onHide={() => {
              manageDialogs('isManageRolesDialogVisible', false);
              resetManageLeadReportersState();
              onLoadReportingDataflow();
            }}
            visible={dataflowState.isManageRolesDialogVisible}>
            <div className={styles.dialog}>
              <ManageLeadReporters
                dataflowId={dataflowId}
                dataflowType={dataflowState.dataflowType}
                isAdmin={isAdmin}
                isCustodian={isCustodian}
                isDataCustodian={isDataCustodian}
                leadReportersDeleted={dataflowState.allReportersDeleted}
                representativesImport={dataflowState.representativesImport}
                selectedDataProviderGroup={{
                  dataProviderGroupId: dataflowState.data.dataProviderGroupId,
                  label: dataflowState.data.dataProviderGroupName
                }}
                setDataProviderSelected={setDataProviderSelected}
                setFormHasLeadReporters={setFormHasLeadReporters}
                setHasRepresentativesWithoutDatasets={setHasRepresentativesWithoutDatasets}
                setRepresentativeImport={isImport =>
                  dataflowDispatch({ type: 'SET_REPRESENTATIVES_IMPORT', payload: isImport })
                }
              />
            </div>
          </Dialog>
        )}

        {dataflowState.isManageRequestersDialogVisible && (
          <Dialog
            className="responsiveDialog"
            footer={shareRightsFooterDialogFooter(usersTypes.REQUESTERS)}
            header={resourcesContext.messages['manageRequestersRights']}
            onHide={() => {
              manageDialogs('isManageRequestersDialogVisible', false);
              resetShareRightsFiltersState();
              if (dataflowState.isRightPermissionsChanged) {
                onLoadReportingDataflow();
                setIsPageLoading(true);
                onRefreshToken();
              }
            }}
            visible={dataflowState.isManageRequestersDialogVisible}>
            <ShareRights
              addConfirmHeader={resourcesContext.messages['addRequesterConfirmHeader']}
              addErrorNotificationKey={'ADD_REQUESTER_ERROR'}
              columnHeader={resourcesContext.messages['requestersEmailColumn']}
              dataflowId={dataflowId}
              dataProviderId={dataProviderId}
              deleteConfirmHeader={resourcesContext.messages['requestersRightsDialogConfirmDeleteHeader']}
              deleteConfirmMessage={resourcesContext.messages['requestersRightsDialogConfirmDeleteQuestion']}
              deleteErrorNotificationKey={'DELETE_REQUESTER_ERROR'}
              editConfirmHeader={resourcesContext.messages['editRequesterConfirmHeader']}
              getErrorNotificationKey={'GET_REQUESTERS_ERROR'}
              isAdmin={isAdmin}
              isUserRightManagementDialogVisible={dataflowState.isUserRightManagementDialogVisible}
              placeholder={resourcesContext.messages['manageRolesRequesterDialogInputPlaceholder']}
              representativeId={representativeId}
              roleOptions={isOpenStatus ? requesterRoleOptionsOpenStatus : requesterRoleOptions}
              saveErrorNotificationKey={'IMPOSSIBLE_REQUESTER_ROLE_ERROR'}
              setIsUserRightManagementDialogVisible={setIsUserRightManagementDialogVisible}
              setRightPermissionsChange={setRightPermissionsChange}
              updateErrorNotificationKey={'UPDATE_REQUESTER_ERROR'}
              userType="requester"
            />
          </Dialog>
        )}

        {dataflowState.isManageReportersDialogVisible && (
          <Dialog
            className="responsiveDialog"
            footer={shareRightsFooterDialogFooter(usersTypes.REPORTERS)}
            header={resourcesContext.messages['manageReportersRights']}
            onHide={() => {
              manageDialogs('isManageReportersDialogVisible', false);
              resetShareRightsFiltersState();
            }}
            visible={dataflowState.isManageReportersDialogVisible}>
            <ShareRights
              addConfirmHeader={resourcesContext.messages['addReporterConfirmHeader']}
              addErrorNotificationKey={'ADD_REPORTER_ERROR'}
              columnHeader={resourcesContext.messages['reportersEmailColumn']}
              dataflowId={dataflowId}
              dataProviderId={dataProviderId}
              deleteConfirmHeader={resourcesContext.messages['reportersRightsDialogConfirmDeleteHeader']}
              deleteConfirmMessage={resourcesContext.messages['reportersRightsDialogConfirmDeleteQuestion']}
              deleteErrorNotificationKey={'DELETE_REPORTER_ERROR'}
              editConfirmHeader={resourcesContext.messages['editReporterConfirmHeader']}
              getErrorNotificationKey={'GET_REPORTERS_ERROR'}
              isUserRightManagementDialogVisible={dataflowState.isUserRightManagementDialogVisible}
              placeholder={resourcesContext.messages['manageRolesReporterDialogInputPlaceholder']}
              representativeId={representativeId}
              roleOptions={reporterRoleOptions}
              saveErrorNotificationKey={'IMPOSSIBLE_REPORTER_ROLE_ERROR'}
              setHasReporters={setHasReporters}
              setIsUserRightManagementDialogVisible={setIsUserRightManagementDialogVisible}
              setRightPermissionsChange={setRightPermissionsChange}
              updateErrorNotificationKey={'UPDATE_REPORTER_ERROR'}
              userType="reporter"
            />
          </Dialog>
        )}

        {dataflowState.isExportDialogVisible && (
          <ConfirmDialog
            disabledConfirm={dataflowState.isExporting}
            header={resourcesContext.messages['exportSchema']}
            labelCancel={resourcesContext.messages['no']}
            labelConfirm={resourcesContext.messages['yes']}
            onConfirm={onConfirmExport}
            onHide={() => manageDialogs('isExportDialogVisible', false)}
            visible={dataflowState.isExportDialogVisible}>
            {resourcesContext.messages['confirmExportSchema']}
          </ConfirmDialog>
        )}

        {dataflowState.isValidateLeadReportersDialogVisible && (
          <ConfirmDialog
            header={resourcesContext.messages['updateUsersPermissionsDialogHeader']}
            labelCancel={resourcesContext.messages['no']}
            labelConfirm={resourcesContext.messages['yes']}
            onConfirm={onConfirmValidateLeadReporters}
            onHide={() => manageDialogs('isValidateLeadReportersDialogVisible', false)}
            visible={dataflowState.isValidateLeadReportersDialogVisible}>
            {resourcesContext.messages['updateUsersPermissionsDialogMessage']}
          </ConfirmDialog>
        )}

        {dataflowState.isDeleteAllLeadReportersDialogVisible && (
          <ConfirmDialog
            header={resourcesContext.messages['deleteAllLeadReportersDialogHeader']}
            labelCancel={resourcesContext.messages['no']}
            labelConfirm={resourcesContext.messages['yes']}
            onConfirm={onConfirmDeleteAllLeadReporters}
            onHide={() => manageDialogs('isDeleteAllLeadReportersDialogVisible', false)}
            visible={dataflowState.isDeleteAllLeadReportersDialogVisible}>
            {resourcesContext.messages['deleteAllLeadReportersDialogMessage']}
          </ConfirmDialog>
        )}

        {dataflowState.isValidateReportersDialogVisible && (
          <ConfirmDialog
            header={resourcesContext.messages['updateUsersPermissionsDialogHeader']}
            labelCancel={resourcesContext.messages['no']}
            labelConfirm={resourcesContext.messages['yes']}
            onConfirm={onConfirmValidateReporters}
            onHide={() => manageDialogs('isValidateReportersDialogVisible', false)}
            visible={dataflowState.isValidateReportersDialogVisible}>
            {resourcesContext.messages['updateUsersPermissionsDialogMessage']}
          </ConfirmDialog>
        )}

        {dataflowState.isReleaseableDialogVisible && (
          <ConfirmDialog
            disabledConfirm={
              dataflowState.data.isReleasable === dataflowState.isReleasable || dataflowState.isFetchingData
            }
            header={resourcesContext.messages['isReleasableDataflowDialogHeader']}
            iconConfirm={dataflowState.isFetchingData && 'spinnerAnimate'}
            labelCancel={resourcesContext.messages['cancel']}
            labelConfirm={resourcesContext.messages['save']}
            onConfirm={onConfirmUpdateIsReleaseable}
            onHide={onCloseIsReleaseableDialog}
            visible={dataflowState.isReleaseableDialogVisible}>
            <Checkbox
              checked={dataflowState.isReleasable}
              id="isReleasableCheckbox"
              inputId="isReleasableCheckbox"
              onChange={() => setIsReleaseable(!dataflowState.isReleasable)}
              role="checkbox"
            />
            <label className={styles.isReleasableLabel} htmlFor="isReleasableCheckbox">
              <span className={styles.pointer} onClick={() => setIsReleaseable(!dataflowState.isReleasable)}>
                {resourcesContext.messages['isReleasableDataflowCheckboxLabel']}
              </span>
            </label>
          </ConfirmDialog>
        )}

        {dataflowState.isAutomaticReportingDeletionDialogVisible && (
          <ConfirmDialog
            disabledConfirm={
              dataflowState.data.isAutomaticReportingDeletion === dataflowState.isAutomaticReportingDeletion ||
              dataflowState.isFetchingData
            }
            header={resourcesContext.messages['isAutomaticReportingDeletionDialogHeader']}
            iconConfirm={dataflowState.isFetchingData && 'spinnerAnimate'}
            labelCancel={resourcesContext.messages['cancel']}
            labelConfirm={resourcesContext.messages['save']}
            onConfirm={onConfirmAutomaticReportingDeletion}
            onHide={onCloseAutomaticReportingDeletion}
            visible={dataflowState.isAutomaticReportingDeletionDialogVisible}>
            <Checkbox
              checked={dataflowState.isAutomaticReportingDeletion}
              id="isAutomaticReportingDeletionCheckbox"
              inputId="isAutomaticReportingDeletionCheckbox"
              onChange={() => setAutomaticReportingDeletion(!dataflowState.isAutomaticReportingDeletion)}
              role="checkbox"
            />
            <label className={styles.isAutomaticReportingDeletionLabel} htmlFor="isAutomaticReportingDeletionCheckbox">
              <span
                className={styles.pointer}
                onClick={() => setAutomaticReportingDeletion(!dataflowState.isAutomaticReportingDeletion)}>
                {resourcesContext.messages['isAutomaticReportingDeletionCheckboxLabel']}
              </span>
            </label>
          </ConfirmDialog>
        )}

        {dataflowState.isRestrictFromPublicDialogVisible && (
          <ConfirmDialog
            confirmTooltip={resourcesContext.messages['restrictFromPublicTooltip']}
            disabledConfirm={
              dataflowState.restrictFromPublic === dataflowState.representative.restrictFromPublic ||
              dataflowState.isFetchingData
            }
            header={resourcesContext.messages['restrictFromPublicDialogHeader']}
            iconConfirm={dataflowState.isFetchingData && 'spinnerAnimate'}
            labelCancel={resourcesContext.messages['cancel']}
            labelConfirm={resourcesContext.messages['save']}
            onConfirm={onConfirmRestrictFromPublic}
            onHide={() => {
              manageDialogs('isRestrictFromPublicDialogVisible', false);
              if (dataflowState.representative.restrictFromPublic !== dataflowState.restrictFromPublic) {
                setRestrictFromPublic(dataflowState.representative.restrictFromPublic);
              }
            }}
            visible={dataflowState.isRestrictFromPublicDialogVisible}>
            <Checkbox
              checked={dataflowState.restrictFromPublic}
              disabled={!dataflowState.representative.restrictFromPublic}
              id="restrictFromPublicCheckbox"
              inputId="restrictFromPublicCheckbox"
              onChange={() => setRestrictFromPublic(!dataflowState.restrictFromPublic)}
              role="checkbox"
            />
            <label className={styles.restrictFromPublic} htmlFor="restrictFromPublicCheckbox">
              <span
                className={dataflowState.representative.restrictFromPublic ? styles.pointer : styles.disabledLabel}
                onClick={() => {
                  if (dataflowState.representative.restrictFromPublic) {
                    setRestrictFromPublic(!dataflowState.restrictFromPublic);
                  }
                }}>
                {resourcesContext.messages['restrictFromPublicCheckboxLabel']}
              </span>
            </label>
            {!dataflowState.representative.restrictFromPublic && (
              <div className={styles.restrictFromPublicNote}>
                {resourcesContext.messages['restrictFromPublicDisabledLabel']}
              </div>
            )}
          </ConfirmDialog>
        )}

        {dataflowState.isShowPublicInfoDialogVisible && (
          <ConfirmDialog
            disabledConfirm={
              dataflowState.data.showPublicInfo === dataflowState.showPublicInfo || dataflowState.isFetchingData
            }
            header={resourcesContext.messages['showPublicInfoDataflowDialogHeader']}
            iconConfirm={dataflowState.isFetchingData && 'spinnerAnimate'}
            labelCancel={resourcesContext.messages['cancel']}
            labelConfirm={resourcesContext.messages['save']}
            onConfirm={onConfirmUpdateShowPublicInfo}
            onHide={onCloseIsShowPublicInfoDialog}
            visible={dataflowState.isShowPublicInfoDialogVisible}>
            <Checkbox
              checked={dataflowState.data.sncData ? false : dataflowState.showPublicInfo}
              disabled={!!dataflowState.data.sncData}
              id="showPublicInfoCheckbox"
              inputId="showPublicInfoCheckbox"
              onChange={() => {
                if (!dataflowState.data.sncData) {
                  dataflowDispatch({
                    type: 'SET_SHOW_PUBLIC_INFO',
                    payload: { showPublicInfo: !dataflowState.showPublicInfo }
                  });
                }
              }}
              role="checkbox"
            />
            <label
              className={styles.showPublicInfo}
              htmlFor="showPublicInfoCheckbox"
              style={{
                color: 'var(--main-font-color)',
                cursor: dataflowState.data.sncData ? 'default' : 'pointer',
                fontSize: '10pt',
                fontWeight: 'bold',
                marginLeft: '6px',
                marginRight: '6px',
                opacity: dataflowState.data.sncData ? 0.5 : 1
              }}>
              <span
                className={dataflowState.data.sncData ? '' : styles.pointer}
                onClick={() => {
                  if (!dataflowState.data.sncData) {
                    dataflowDispatch({
                      type: 'SET_SHOW_PUBLIC_INFO',
                      payload: { showPublicInfo: !dataflowState.showPublicInfo }
                    });
                  }
                }}>
                {dataflowState.data.sncData
                  ? resourcesContext.messages['showPublicInfoDataflowCheckboxLabelNotDueToSnc']
                  : resourcesContext.messages['showPublicInfoDataflowCheckboxLabel']}
              </span>
            </label>
          </ConfirmDialog>
        )}

        {dataflowState.isImportLeadReportersVisible && (
          <CustomFileUpload
            accept={getImportExtensions}
            bigData={dataflowState.data.bigData}
            chooseLabel={resourcesContext.messages['selectFile']}
            dialogHeader={`${resourcesContext.messages['importLeadReporters']}`}
            dialogOnHide={() => manageDialogs('isImportLeadReportersVisible', false)}
            dialogVisible={dataflowState.isImportLeadReportersVisible}
            infoTooltip={infoExtensionsTooltip}
            invalidExtensionMessage={resourcesContext.messages['invalidExtensionFile']}
            isDialog={true}
            name="file"
            onUpload={onUploadLeadReporters}
            url={`${window.env.REACT_APP_BACKEND}${getUrl(RepresentativeConfig.importFile, {
              dataflowId,
              dataProviderGroupId: dataflowState.dataProviderSelected.dataProviderGroupId
            })}`}
          />
        )}

        {dataflowState.isImportAndReplaceLeadReportersVisible && (
          <CustomFileUpload
            accept={getImportExtensions}
            bigData={dataflowState.data.bigData}
            chooseLabel={resourcesContext.messages['selectFile']}
            dialogHeader={`${resourcesContext.messages['importAndReplaceLeadReporters']}`}
            dialogOnHide={() => manageDialogs('isImportAndReplaceLeadReportersVisible', false)}
            dialogVisible={dataflowState.isImportAndReplaceLeadReportersVisible}
            infoTooltip={infoExtensionsTooltip}
            invalidExtensionMessage={resourcesContext.messages['invalidExtensionFile']}
            isDialog={true}
            name="file"
            onUpload={onUploadAndReplaceLeadReporters}
            url={`${window.env.REACT_APP_BACKEND}${getUrl(RepresentativeConfig.importAndReplaceFile, {
              dataflowId,
              dataProviderGroupId: dataflowState.dataProviderSelected.dataProviderGroupId
            })}`}
          />
        )}

        {dataflowState.isUserListVisible && (
          <Dialog
            className="responsiveDialog"
            footer={
              dataflowState.status === config.dataflowStatus.OPEN
                ? renderUserListDialogFooter()
                : renderDialogFooterCloseBtn('isUserListVisible')
            }
            header={
              dataflowState.status === config.dataflowStatus.OPEN
                ? TextByDataflowTypeUtils.getLabelByDataflowType(
                    resourcesContext.messages,
                    dataflowState.dataflowType,
                    'userListDialogHeader'
                  )
                : resourcesContext.messages['dataflowUsersList']
            }
            onHide={() => {
              manageDialogs('isUserListVisible', false);
              resetUserListFiltersState();
            }}
            visible={dataflowState.isUserListVisible}>
            <UserList
              dataflowId={dataflowId}
              dataflowType={dataflowState.dataflowType}
              representativeId={isObserver ? representativeId : dataProviderId}
            />
          </Dialog>
        )}

        <PropertiesDialog dataflowState={dataflowState} manageDialogs={manageDialogs} />

        {dataflowState.isReportingDataflowDialogVisible && (
          <ManageDataflow
            dataflowId={dataflowId}
            dataProviderGroup={dataflowState.dataProviderGroup}
            deliveryDate={
              dataflowState.dataCollectionDueDate
                ? dayjs(dataflowState.dataCollectionDueDate).format(userContext.userProps.dateFormat)
                : dayjs(dataflowState?.data?.expirationDate).format(userContext.userProps.dateFormat)
            }
            hasRepresentatives={dataflowState.data.representatives.length !== 0}
            isAdmin={isAdmin}
            isCustodian={isLeadDesigner}
            isDataflowOpen={isOpenStatus}
            isEditing={true}
            isUpdatingUserText={isUpdatingUserText}
            isVisible={dataflowState.isReportingDataflowDialogVisible}
            manageDialogs={manageDialogs}
            manualAcceptance={dataflowState.data.manualAcceptance}
            obligation={obligation}
            onEditDataflow={onEditDataflow}
            onLoadReportingDataflow={onLoadReportingDataflow}
            onUpdateAddUserText={onUpdateAddUserText}
            onUpdateSoftDelete={onUpdateSoftDelete}
            resetDeliveryDate={resetDeliveryDate}
            resetObligations={resetObligations}
            setCheckedObligation={setCheckedObligation}
            state={dataflowState}
          />
        )}

        {dataflowState.isCitizenScienceDataflowDialogVisible && (
          <ManageDataflow
            dataflowId={dataflowId}
            dataProviderGroup={dataflowState.dataProviderGroup}
            deliveryDate={
              dataflowState.dataCollectionDueDate
                ? dayjs(dataflowState.dataCollectionDueDate).format(userContext.userProps.dateFormat)
                : dayjs(dataflowState?.data?.expirationDate).format(userContext.userProps.dateFormat)
            }
            hasRepresentatives={dataflowState.data.representatives.length !== 0}
            isAdmin={isAdmin}
            isCitizenScienceDataflow={dataflowState.dataflowType === 'CITIZEN_SCIENCE'}
            isCustodian={isLeadDesigner}
            isDataflowOpen={isOpenStatus}
            isEditing={true}
            isVisible={dataflowState.isCitizenScienceDataflowDialogVisible}
            manageDialogs={manageDialogs}
            obligation={obligation}
            onUpdateAddUserText={onUpdateAddUserText}
            onEditDataflow={onEditDataflow}
            onLoadReportingDataflow={onLoadReportingDataflow}
            onUpdateSoftDelete={onUpdateSoftDelete}
            resetObligations={resetObligations}
            setCheckedObligation={setCheckedObligation}
            state={dataflowState}
          />
        )}

        {dataflowState.isBusinessDataflowDialogVisible && (
          <ManageBusinessDataflow
            className="responsiveDialog"
            dataflowId={dataflowId}
            hasRepresentatives={dataflowState.data.representatives.length !== 0}
            isAdmin={dataflowState.isAdmin}
            isEditing={true}
            isVisible={dataflowState.isBusinessDataflowDialogVisible}
            manageDialogs={manageDialogs}
            obligation={obligation}
            onEditDataflow={onEditDataflow}
            onLoadReportingDataflow={onLoadReportingDataflow}
            onUpdateSoftDelete={onUpdateSoftDelete}
            resetObligations={resetObligations}
            state={{
              name: dataflowState.name,
              description: dataflowState.description,
              deleted: dataflowState.data.deleted,
              status: dataflowState.status,
              fmeUserId: dataflowState.data.fmeUserId,
              fmeUserName: dataflowState.data.fmeUserName,
              dataProviderGroupId: dataflowState.data.dataProviderGroupId,
              dataProviderGroupName: dataflowState.data.dataProviderGroupName,
              isSoftDeleteDialogVisible: dataflowState.isSoftDeleteDialogVisible,
              isReverseSoftDeleteDialogVisible: dataflowState.isReverseSoftDeleteDialogVisible,
              preparationEnabled: dataflowState.data.preparationEnabled
            }}
          />
        )}

        {dataflowState.isReportingObligationsDialogVisible && (
          <Dialog
            footer={renderObligationFooter()}
            header={resourcesContext.messages['reportingObligations']}
            onHide={onHideObligationDialog}
            style={{ width: '95%' }}
            visible={dataflowState.isReportingObligationsDialogVisible}>
            <ReportingObligations obligationChecked={obligation} setCheckedObligation={setCheckedObligation} />
          </Dialog>
        )}

        {dataflowState.isDeliveryDateDialogVisible && (
          <ConfirmDialog
            className={styles.calendarConfirm}
            confirmTooltip={dataflowState.isSameExpirationDate && resourcesContext.messages['newDeliveryDate']}
            disabledConfirm={isNil(dataflowState.dataCollectionDueDate) || dataflowState.isSameExpirationDate}
            header={resourcesContext.messages['changeDeliveryDate']}
            labelCancel={resourcesContext.messages['close']}
            labelConfirm={resourcesContext.messages['save']}
            onConfirm={onConfirmDeliveryDateDialog}
            onHide={onHideDeliveryDateDialog}
            visible={dataflowState.isDeliveryDateDialogVisible}>
            {hasExpirationDate ? (
              <p
                dangerouslySetInnerHTML={{
                  __html: TextUtils.parseText(resourcesContext.messages['dataCollectionExpirationDate'], {
                    expirationData: dayjs(dataflowState.obligations.expirationDate).format(
                      userContext.userProps.dateFormat
                    )
                  })
                }}></p>
            ) : (
              <p className={styles.dataCollectionDialogMessagesWrapper}>
                <span>{`${resourcesContext.messages['chooseExpirationDate']}`}</span>
                <span>{`${resourcesContext.messages['chooseExpirationDateSecondLine']}`}</span>
              </p>
            )}
            <Calendar
              className={styles.calendar}
              inline={true}
              monthNavigator={true}
              onChange={event => setDataCollectionDueDate(event.target.value)}
              value={
                dataflowState.dataCollectionDueDate
                  ? dataflowState.dataCollectionDueDate
                  : new Date(dayjs(dataflowState?.data?.expirationDate).format('ddd MMM DD YYYY'))
              }
              yearNavigator={true}
            />
          </ConfirmDialog>
        )}

        {dataflowState.isApiKeyDialogVisible && (
          <ApiKeyDialog
            dataflowId={dataflowId}
            dataProviderId={dataProviderId}
            isApiKeyDialogVisible={dataflowState.isApiKeyDialogVisible}
            isCustodian={isLeadDesigner}
            manageDialogs={manageDialogs}
          />
        )}

        {dataflowState.isDatasetsInfoDialogVisible && (
          <Dialog
            footer={renderDialogFooterCloseBtn('isDatasetsInfoDialogVisible')}
            header={`${resourcesContext.messages['datasetsInfo']} - ${resourcesContext.messages['dataflowId']}: ${dataflowState.id}`}
            onHide={() => {
              manageDialogs('isDatasetsInfoDialogVisible', false);
              resetDatasetInfoFiltersState();
            }}
            visible={dataflowState.isDatasetsInfoDialogVisible}>
            <DatasetsInfo dataflowId={dataflowId} dataflowType={dataflowState.dataflowType} />
          </Dialog>
        )}
      </div>
    </div>
  );
};
