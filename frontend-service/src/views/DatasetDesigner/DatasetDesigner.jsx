import { Fragment, useContext, useEffect, useReducer, useRef, useState, useMemo } from 'react';
import { useParams } from 'react-router-dom';
import ReactTooltip from 'react-tooltip';

import isEmpty from 'lodash/isEmpty';
import isNil from 'lodash/isNil';
import isUndefined from 'lodash/isUndefined';

import styles from './DatasetDesigner.module.scss';

import { config } from 'conf';
import { DatasetConfig } from 'repositories/config/DatasetConfig';
import { DatasetSchemaRequesterEmptyHelpConfig } from 'conf/help/datasetSchema/requester/empty';
import { DatasetSchemaRequesterWithTabsHelpConfig } from 'conf/help/datasetSchema/requester/withTabs';

import { Button } from 'views/_components/Button';
import { CharacterCounter } from 'views/_components/CharacterCounter';
import { Checkbox } from 'views/_components/Checkbox';
import { CustomFileUpload } from 'views/_components/CustomFileUpload';
import { DatasetDashboardDialog } from 'views/_components/DatasetDashboardDialog';
import { DatasetDeleteDataDialog } from 'views/_components/DatasetDeleteDataDialog';
import { DatasetsInfo } from 'views/_components/DatasetsInfo';
import { DatasetValidateDialog } from 'views/_components/DatasetValidateDialog';
import { Dialog } from 'views/_components/Dialog';
import { DownloadFile } from 'views/_components/DownloadFile';
import { Dropdown } from 'views/_components/Dropdown';
import { InputTextarea } from 'views/_components/InputTextarea';
import { Integrations } from './_components/Integrations';
import { MainLayout } from 'views/_components/Layout';
import { ManageUniqueConstraint } from './_components/ManageUniqueConstraint';
import { Menu } from 'views/_components/Menu';
import { QCList } from 'views/_components/QCList';
import { ImportedFilesDialog } from './_components/ImportedFilesDialog';
import { QCGenericHistory } from './_components/QCGenericHistory';
import { ShowValidationsList } from 'views/_components/ShowValidationsList';
import { Snapshots } from 'views/_components/Snapshots';
import { Spinner } from 'views/_components/Spinner';
import { TabsDesigner } from './_components/TabsDesigner';
import { TabularSwitch } from 'views/_components/TabularSwitch';
import { Title } from 'views/_components/Title';
import { Toolbar } from 'views/_components/Toolbar';
import { UniqueConstraints } from './_components/UniqueConstraints';
import { Validations } from 'views/DatasetDesigner/_components/Validations';
import { Webforms } from 'views/Webforms';

import { DataflowService } from 'services/DataflowService';
import { DatasetService } from 'services/DatasetService';
import { IntegrationService } from 'services/IntegrationService';
import { ValidationService } from 'services/ValidationService';
import { WebformService } from 'services/WebformService';

import { ActionsContext } from 'views/_functions/Contexts/ActionsContext';
import { LeftSideBarContext } from 'views/_functions/Contexts/LeftSideBarContext';
import { NotificationContext } from 'views/_functions/Contexts/NotificationContext';
import { ResourcesContext } from 'views/_functions/Contexts/ResourcesContext';
import { SnapshotContext } from 'views/_functions/Contexts/SnapshotContext';
import { UserContext } from 'views/_functions/Contexts/UserContext';
import { ValidationContext } from 'views/_functions/Contexts/ValidationContext';

import { designerReducer } from './_functions/Reducers/designerReducer';

import { useApplyFilters } from 'views/_functions/Hooks/useApplyFilters';
import { useBreadCrumbs } from 'views/_functions/Hooks/useBreadCrumbs';
import { useCheckNotifications } from 'views/_functions/Hooks/useCheckNotifications';
import { useDatasetDesigner } from 'views/_components/Snapshots/_hooks/useDatasetDesigner';
import { useFilters } from 'views/_functions/Hooks/useFilters';

import { CurrentPage, ExtensionUtils, MetadataUtils, QuerystringUtils } from 'views/_functions/Utils';
import { DatasetDesignerUtils } from './_functions/Utils/DatasetDesignerUtils';
import { DatasetUtils } from 'services/_utils/DatasetUtils';
import { getUrl } from 'repositories/_utils/UrlUtils';
import { LocalUserStorageUtils } from 'services/_utils/LocalUserStorageUtils';
import { TextUtils } from 'repositories/_utils/TextUtils';
import { QcSeverityDialog } from 'views/_components/QcSeverityDialog';

import dayjs from 'dayjs';

export const DatasetDesigner = ({ isReferenceDataset = false }) => {
  const { dataflowId, datasetId } = useParams();

  const actionsContext = useContext(ActionsContext);
  const leftSideBarContext = useContext(LeftSideBarContext);
  const notificationContext = useContext(NotificationContext);
  const resourcesContext = useContext(ResourcesContext);
  const userContext = useContext(UserContext);
  const validationContext = useContext(ValidationContext);

  const { resetFilterState } = useApplyFilters('uniqueConstraints');

  const [allSqlValidationRunning, setAllSqlValidationRunning] = useState(false);
  const [needsRefreshUnique, setNeedsRefreshUnique] = useState(true);
  const [selectedCustomImportIntegration, setSelectedCustomImportIntegration] = useState({
    id: null,
    name: ''
  });
  const [selectedView, setSelectedView] = useState(
    QuerystringUtils.getUrlParamValue('view') !== '' ? QuerystringUtils.getUrlParamValue('view') : 'design'
  );
  const [sqlValidationRunning, setSqlValidationRunning] = useState(false);
  const [editingStatus, setEditingStatus] = useState({
    editor: null,
    isEditing: false
  });
  const [isIcebergCreated, setIsIcebergCreated] = useState(false);
  const [isLoadingIceberg, setIsLoadingIceberg] = useState(false);
  const [noEditableCheck, setNoEditableCheck] = useState(false);
  const [tableImportedMetadata, setTableImportedMetadata] = useState({});
  const [isQcSeverityDialogVisible, setIsQcSeverityDialogVisible] = useState(false);
  const [automaticQCsDefaultLevelError, setAutomaticQCsDefaultLevelError] = useState('');
  const [uploadingFileName, setUploadingFileName] = useState('');

  const [designerState, designerDispatch] = useReducer(designerReducer, {
    areLoadedSchemas: false,
    arePrefilledTablesDeleted: false,
    areUpdatingTables: false,
    availableInPublic: true,
    bigData: false,
    constraintManagingId: '',
    dashDialogVisible: false,
    dataflowName: '',
    dataflowType: '',
    datasetDescription: '',
    datasetHasData: false,
    datasetProgressBarSteps: [
      {
        stepNumber: 1,
        labelCompleted: resourcesContext.messages['importedData'],
        labelUndone: resourcesContext.messages['importData'],
        labelRunning: resourcesContext.messages['importingData'],
        labelError: resourcesContext.messages['importDataError']
      },
      {
        stepNumber: 2,
        labelCompleted: resourcesContext.messages['validatedData'],
        labelUndone: resourcesContext.messages['validateData'],
        labelRunning: resourcesContext.messages['validatingData'],
        labelError: resourcesContext.messages['validatingDataError'],
        isRunning: true
      }
    ],
    datasetProgressBarCurrentStep: 0,
    datasetSchema: {},
    datasetSchemaAllTables: [],
    datasetSchemaId: '',
    datasetSchemaName: '',
    datasetSchemas: [],
    datasetStatistics: [],
    dataViewerOptions: {
      isGroupedValidationDeleted: false,
      isGroupedValidationSelected: false,
      selectedRuleId: '',
      selectedRuleLevelError: '',
      selectedRuleMessage: '',
      selectedShortCode: '',
      selectedTableSchemaId: null,
      tableSchemaId: QuerystringUtils.getUrlParamValue('tab')
    },
    exportButtonsList: [],
    exportDatasetFileType: '',
    externalOperationsList: { export: [], import: [], importOtherSystems: [] },
    hasQCsHistory: false,
    hasWritePermissions: false,
    importButtonsList: [],
    initialDatasetDescription: '',
    isCitizenScienceDataflow: false,
    isConfigureWebformDialogVisible: false,
    isDataflowOpen: false,
    isDatasetsInfoDialogVisible: false,
    isDataUpdated: false,
    isDownloadingQCRules: false,
    isDownloadingValidations: false,
    isDownloadingWebform: false,
    isDuplicatedToManageUnique: false,
    isExportTableSchemaDialogVisible: false,
    isHistoryDialogVisible: false,
    isImportDatasetDialogVisible: false,
    isImportOtherSystemsDialogVisible: false,
    isImportTableSchemaDialogVisible: false,
    isIntegrationListDialogVisible: false,
    isIntegrationManageDialogVisible: false,
    isLoading: true,
    isLoadingFile: false,
    isManageUniqueConstraintDialogVisible: false,
    isRefreshHighlighted: false,
    isShowWebformConfigurationDialogVisible: false,
    isTableCreated: false,
    isUniqueConstraintCreating: false,
    isUniqueConstraintsListDialogVisible: false,
    isUniqueConstraintUpdating: false,
    isValidationsTabularView: false,
    isValidationViewerVisible: false,
    levelErrorTypes: [],
    manageUniqueConstraintData: {
      fieldData: [],
      isTableCreationMode: false,
      tableSchemaId: null,
      tableSchemaName: '',
      uniqueId: null
    },
    metaData: {},
    previousWebform: null,
    referenceDataset: false,
    refresh: false,
    replaceData: false,
    schemaTables: [],
    selectedImportExtension: null,
    selectedWebform: undefined,
    sncData: false,
    tabs: [],
    uniqueConstraintsList: [],
    validationListDialogVisible: false,
    viewType: {
      design: TextUtils.areEquals(QuerystringUtils.getUrlParamValue('view'), 'design'),
      tabularData: TextUtils.areEquals(QuerystringUtils.getUrlParamValue('view'), 'tabularData'),
      webform: TextUtils.areEquals(QuerystringUtils.getUrlParamValue('view'), 'webform')
    },
    webform: null,
    webformOptions: [],
    webformOptionsLoadingStatus: 'pending'
  });

  const { resetFiltersState: resetDatasetInfoFiltersState } = useFilters('datasetInfo');
  const { resetFiltersState: resetUserListFiltersState } = useFilters('userList');

  const {
    arePrefilledTablesDeleted,
    datasetDescription,
    datasetSchemaAllTables,
    dataViewerOptions,
    isDataflowOpen,
    isDesignDatasetEditorRead,
    isImportOtherSystemsDialogVisible,
    webformOptions,
    webformOptionsLoadingStatus
  } = designerState;

  const isAdmin = userContext.hasPermission([config.permissions.roles.ADMIN.key]);
  const isCustodian = userContext.hasPermission([config.permissions.roles.CUSTODIAN.key]);
  const isDataflowCustodian = userContext.hasContextAccessPermission(config.permissions.prefixes.DATAFLOW, dataflowId, [
    config.permissions.roles.CUSTODIAN.key
  ]);
  const userName = userContext.name;

  const exportMenuRef = useRef();
  const importMenuRef = useRef();

  const {
    isLoadingSnapshotListData,
    isSnapshotDialogVisible,
    isSnapshotsBarVisible,
    setIsSnapshotDialogVisible,
    setIsSnapshotsBarVisible,
    snapshotDispatch,
    snapshotListData,
    snapshotState
  } = useDatasetDesigner(dataflowId, datasetId, designerState.datasetSchemaId);

  useBreadCrumbs({
    currentPage: isReferenceDataset ? CurrentPage.REFERENCE_DATASET_DESIGNER : CurrentPage.DATASET_DESIGNER,
    dataflowId,
    dataflowType: designerState.dataflowType,
    isLoading: designerState.isLoading,
    referenceDataflowId: dataflowId
  });

  useEffect(() => {
    leftSideBarContext.removeModels();
    getEditingStatus();
    onGetIcebergTables();
    onLoadSchema();
    callSetMetaData();
    if (isEmpty(webformOptions)) {
      getWebformList();
    }
  }, []);

  useEffect(() => {
    leftSideBarContext.removeModels();

    if (isAdmin || isCustodian) {
      leftSideBarContext.addModels([
        {
          className: 'dataflow-help-datasets-info-step',
          icon: 'listClipboard',
          isVisible: true,
          label: 'datasetsInfo',
          onClick: () => manageDialogs('isDatasetsInfoDialogVisible', true),
          title: 'datasetsInfo'
        }
      ]);
    }
  }, [userContext]);

  useEffect(() => {
    if (!isUndefined(userContext.contextRoles)) {
      if (userContext.accessRole[0] !== config.permissions.roles.EDITOR_READ.key && !isDataflowOpen) {
        if (datasetSchemaAllTables.length > 1) {
          leftSideBarContext.addHelpSteps(
            DatasetSchemaRequesterWithTabsHelpConfig,
            'datasetSchemaRequesterWithTabsHelpConfig'
          );
        } else {
          leftSideBarContext.addHelpSteps(
            DatasetSchemaRequesterEmptyHelpConfig,
            'datasetSchemaRequesterEmptyHelpConfig'
          );
        }
      } else {
        leftSideBarContext.removeHelpSteps();
      }
    }
  }, [userContext, designerState.areLoadingSchemas, designerState.areUpdatingTables]);

  useEffect(() => {
    if (designerState.validationListDialogVisible) {
      validationContext.resetReOpenOpener();
    }
  }, [designerState.validationListDialogVisible]);

  useEffect(() => {
    if (window.location.search !== '' && !isNil(dataViewerOptions.tableSchemaId)) {
      changeUrl();
    } else {
      changeUrl(true);
    }
  }, [designerState.viewType, dataViewerOptions.tableSchemaId]);

  useEffect(() => {
    if (designerState.datasetSchemaId) getFileExtensions();
  }, [designerState.datasetSchemaId, designerState.isImportDatasetDialogVisible, designerState.isDataUpdated]);

  useEffect(() => {
    getExportList();
  }, [designerState.datasetSchemaName, designerState.externalOperationsList]);

  useEffect(() => {
    getImportList();
  }, [designerState.externalOperationsList]);

  useEffect(() => {
    actionsContext.testProcess(datasetId);
  }, [datasetId]);

  useEffect(() => {
    if (!isUndefined(userContext.contextRoles)) {
      const isDataflowOpen =
        userContext.hasPermission(
          [config.permissions.roles.CUSTODIAN.key, config.permissions.roles.STEWARD.key],
          `${config.permissions.prefixes.DATAFLOW}${dataflowId}`
        ) && designerState?.metaData?.dataflow?.status === config.dataflowStatus.OPEN;
      const isDesignDatasetEditorRead =
        userContext.hasPermission(
          [config.permissions.roles.EDITOR_READ.key],
          `${config.permissions.prefixes.DATAFLOW}${dataflowId}`
        ) && designerState?.metaData?.dataflow?.status === config.dataflowStatus.DESIGN;

      designerDispatch({
        type: 'IS_DATAFLOW_EDITABLE',
        payload: { isDataflowOpen, isDesignDatasetEditorRead }
      });
    }
  }, [userContext, designerState?.metaData?.dataflow?.status]);

  useEffect(() => {
    if (notificationContext.hidden.some(notification => notification.key === 'EXPORT_DATASET_FAILED_EVENT')) {
      actionsContext.changeExportDatasetState(false);
    }

    if (notificationContext.hidden.some(notification => notification.key === 'DOWNLOAD_VALIDATIONS_FAILED_EVENT')) {
      setIsDownloadingValidations(false);
    }

    if (notificationContext.hidden.some(notification => notification.key === 'EXPORT_QC_FAILED_EVENT')) {
      setIsDownloadingQCRules(false);
    }
  }, [notificationContext.hidden]);

  useEffect(() => {
    if (!isUndefined(designerState.metaData)) {
      getTableImportedMetadata();
    }
  }, [designerState.metaData]);

  const onGetIcebergTables = async () => {
    const icebergTables = await DataflowService.getIcebergTables({ dataflowId, datasetId });
    setIsIcebergCreated(!isEmpty(icebergTables?.data));
  };

  const refreshUniqueList = value => setNeedsRefreshUnique(value);

  const callSetMetaData = async () => {
    const metaData = await getMetadata({ datasetId, dataflowId });
    designerDispatch({
      type: 'GET_METADATA',
      payload: {
        bigData: metaData.dataflow.bigData,
        dataflowName: metaData.dataflow.name,
        dataflowType: metaData.dataflow.type,
        metaData,
        schemaName: metaData.dataset.name,
        sncData: metaData.dataflow.sncData
      }
    });

    const stepStatus = DatasetUtils.getDatasetStepRunningStatus(metaData.dataset.datasetRunningStatus);
    designerDispatch({
      type: 'SET_PROGRESS_STEP_BAR',
      payload: stepStatus
    });
  };

  const changeMode = viewMode => designerDispatch({ type: 'SET_VIEW_MODE', payload: { value: viewMode } });

  const changeUrl = (changeOnlyView = false) => {
    const activedViews = Object.keys(designerState.viewType).filter(view => designerState.viewType[view]);
    const view = activedViews.length > 0 ? activedViews[0] : 'design';
    setSelectedView(view);
    window.history.replaceState(
      null,
      null,
      !changeOnlyView
        ? `?tab=${
            QuerystringUtils.getUrlParamValue('tab') !== ''
              ? QuerystringUtils.getUrlParamValue('tab')
              : dataViewerOptions.tableSchemaId
          }${`&view=${view}`}`
        : `?tab=${QuerystringUtils.getUrlParamValue('tab')}${`&view=${view}`}`
    );
  };

  const getEditingStatus = async () => {
    try {
      const editingStatusData = await DatasetService.getEditingStatus({ datasetId });

      setEditingStatus({
        editor: editingStatusData?.data?.editor,
        isEditing: editingStatusData?.data?.isEditing
      });
    } catch (error) {
      console.error('DatasetDesigner - getEditingStatus.', error);
    }
  };

  const getExportList = () => {
    const { externalOperationsList } = designerState;

    const internalExtensionsList = config.exportTypes.exportDatasetTypes
      .map(type => {
        const extensionsTypes = !isNil(type.code) && type.code.split('+');

        if (designerState?.bigData) {
          if (extensionsTypes?.includes('zip') && extensionsTypes?.includes('csv')) {
            return {
              command: () => onExportDataInternalExtension(type.code),
              icon: extensionsTypes[0],
              label: resourcesContext.messages[type.key]
            };
          } else {
            return null;
          }
        } else {
          return {
            command: () => onExportDataInternalExtension(type.code),
            icon: extensionsTypes[0],
            label: resourcesContext.messages[type.key]
          };
        }
      })
      .filter(item => item !== null);

    const externalIntegrationsNames = !isEmpty(externalOperationsList.export)
      ? [
          {
            label: resourcesContext.messages['customExports'],
            items: externalOperationsList.export.map(type => {
              return {
                command: () => onExportDataExternalIntegration(type.id),
                icon: type.fileExtension,
                label: `${type.name} (.${type.fileExtension})`
              };
            })
          }
        ]
      : [];

    designerDispatch({
      type: 'GET_EXPORT_LIST',
      payload: { exportList: internalExtensionsList.concat(externalIntegrationsNames) }
    });
  };

  const getTableImportedMetadata = async () => {
    if (
      designerState.metaData?.dataset?.datasetType === 'DESIGN' ||
      designerState.metaData?.dataset?.datasetType === 'REFERENCE' ||
      designerState.metaData?.dataset?.datasetType === 'REPORTING' ||
      designerState.metaData?.dataset?.datasetType === 'TEST'
    ) {
      try {
        const res = await DatasetService.getTableImportedMetadata({ datasetId });
        setTableImportedMetadata(res.data);
      } catch (error) {
        console.error('Dataset - getWebformList.', error);
        notificationContext.add({ type: 'LOADING_WEBFORM_OPTIONS_ERROR' }, true);
      }
    }
  };

  const getImportList = () => {
    const internalExtensionsList = config.importTypes.importDatasetTypes.map(type => {
      const extensionsTypes = !isNil(type.code) && type.code.split('+');
      return {
        command: () => {
          manageDialogs('isImportDatasetDialogVisible', true);
          designerDispatch({
            type: 'GET_SELECTED_IMPORT_EXTENSION',
            payload: { selectedImportExtension: type.code }
          });
          setSelectedCustomImportIntegration({ id: null, name: resourcesContext.messages[type.key] });
        },
        icon: extensionsTypes[0],
        label: resourcesContext.messages[type.key]
      };
    });

    const { externalOperationsList } = designerState;

    const importFromFile = !isEmpty(externalOperationsList.import)
      ? [
          {
            label: resourcesContext.messages['customImports'],
            items: externalOperationsList.import.map(type => {
              return {
                command: () => {
                  manageDialogs('isImportDatasetDialogVisible', true);
                  designerDispatch({
                    type: 'GET_SELECTED_IMPORT_EXTENSION',
                    payload: { selectedImportExtension: type.fileExtension }
                  });
                  setSelectedCustomImportIntegration({ id: type.id, name: `${type.name} (.${type.fileExtension})` });
                },
                icon: type.fileExtension,
                label: `${type.name} (.${type.fileExtension})`
              };
            })
          }
        ]
      : [];

    const importOtherSystems = !isEmpty(externalOperationsList.importOtherSystems)
      ? [
          {
            label: resourcesContext.messages['importPreviousData'],
            items: externalOperationsList.importOtherSystems.map(importOtherSystem => ({
              id: importOtherSystem.id,
              label: importOtherSystem.name,
              icon: 'upload',
              command: () => {
                setSelectedCustomImportIntegration({ id: importOtherSystem.id, name: importOtherSystem.name });
                manageDialogs('isImportOtherSystemsDialogVisible', true);
              }
            }))
          }
        ]
      : [];

    designerDispatch({
      type: 'GET_IMPORT_LIST',
      payload: { importList: internalExtensionsList.concat(importFromFile).concat(importOtherSystems) }
    });
  };

  const getFileExtensions = async () => {
    try {
      const allExtensions = await IntegrationService.getAllExtensionsOperations(
        dataflowId,
        designerState.datasetSchemaId
      );
      const externalOperations = ExtensionUtils.groupOperations('operation', allExtensions);
      designerDispatch({
        type: 'LOAD_EXTERNAL_OPERATIONS',
        payload: {
          export: externalOperations.export,
          import: externalOperations.import,
          importOtherSystems: externalOperations.importOtherSystems
        }
      });
    } catch (error) {
      console.error('DatasetDesigner - getFileExtensions.', error);
      notificationContext.add({ type: 'LOADING_FILE_EXTENSIONS_ERROR' }, true);
    }
  };

  const getMetadata = async ids => {
    try {
      return await MetadataUtils.getMetadata(ids);
    } catch (error) {
      console.error('DatasetDesigner - getMetadata.', error);
      notificationContext.add({ type: 'GET_METADATA_ERROR', content: { dataflowId, datasetId } }, true);
    } finally {
      setIsLoading(false);
    }
  };

  const getStatisticsById = async (datasetId, tableSchemaNames) => {
    try {
      return await DatasetService.getStatistics(datasetId, tableSchemaNames);
    } catch (error) {
      console.error('DatasetDesigner - getStatisticsById.', error);
      throw new Error('ERROR_STATISTICS_BY_ID_ERROR');
    }
  };

  const getUniqueConstraintsList = data => designerDispatch({ type: 'GET_UNIQUES', payload: { data } });

  const getWebformList = async () => {
    setWebformOptionsLoadingStatus('pending');

    try {
      const data = await WebformService.getAll();
      data.unshift({ id: null, label: resourcesContext.messages['notSelectedWebformOption'], value: null, name: null });
      designerDispatch({ type: 'GET_WEBFORMS', payload: { data } });
      setWebformOptionsLoadingStatus('success');
    } catch (error) {
      console.error('DatasetsDesigner - getWebformList.', error);
      setWebformOptionsLoadingStatus('failed');
      notificationContext.add({ type: 'LOADING_WEBFORM_OPTIONS_ERROR' }, true);
    }
  };

  const setIsTableCreated = isTableCreated => {
    designerDispatch({ type: 'SET_IS_TABLE_CREATED', payload: { isTableCreated } });
  };

  const setIsLoading = value => designerDispatch({ type: 'SET_IS_LOADING', payload: { value } });

  const setWebformOptionsLoadingStatus = loadingStatus =>
    designerDispatch({ type: 'SET_WEBFORM_OPTIONS_LOADING_STATUS', payload: { loadingStatus } });

  const manageDialogs = (dialog, value, secondDialog, secondValue) => {
    designerDispatch({ type: 'MANAGE_DIALOGS', payload: { dialog, value, secondDialog, secondValue } });
  };

  const manageUniqueConstraint = data => designerDispatch({ type: 'MANAGE_UNIQUE_CONSTRAINT_DATA', payload: { data } });

  const onBlurDescription = description => {
    if (description !== designerState.initialDatasetDescription) {
      onUpdateDescription(description);
    }
  };

  const onChangeAvailableInPublicView = async checked => {
    try {
      designerDispatch({ type: 'SET_AVAILABLE_PUBLIC_VIEW', payload: checked });
      await DatasetService.updateDatasetDesign(datasetId, { availableInPublic: checked });
    } catch (error) {
      console.error('DatasetDesigner - onChangeAvailableInPublicView.', error);
    }
  };

  const onChangeReferenceDataset = async checked => {
    try {
      designerDispatch({ type: 'SET_REFERENCE_DATASET', payload: checked });
      await DatasetService.updateDatasetDesign(datasetId, { referenceDataset: checked });
    } catch (error) {
      console.error('DatasetDesigner - onChangeReferenceDataset.', error);
    }
  };

  const onChangeReference = (tabs, datasetSchemaId) => {
    const inmDatasetSchemas = [...designerState.datasetSchemas];
    const datasetSchemaIndex = DatasetDesignerUtils.getIndexById(datasetSchemaId, inmDatasetSchemas);
    inmDatasetSchemas[datasetSchemaIndex].tables = tabs;
    if (!isNil(inmDatasetSchemas)) {
      inmDatasetSchemas.forEach(datasetSchema =>
        datasetSchema.tables.forEach(table => {
          if (!table.addTab && !isUndefined(table.records)) {
            table.records.forEach(record =>
              record.fields.forEach(field => {
                if (!isNil(field) && field.pk) {
                  if (DatasetDesignerUtils.getCountPKUseInAllSchemas(field.fieldId, inmDatasetSchemas) > 0) {
                    table.hasPKReferenced = true;
                    field.pkReferenced = true;
                  } else {
                    table.hasPKReferenced = false;
                    field.pkReferenced = false;
                  }
                }
              })
            );
          }
        })
      );
    }
    designerDispatch({ type: 'LOAD_DATASET_SCHEMAS', payload: { schemas: inmDatasetSchemas } });
  };

  const onChangeView = value => {
    const viewType = { ...designerState.viewType };
    Object.keys(viewType).forEach(view => {
      viewType[view] = false;
      viewType[value] = true;
    });

    designerDispatch({ type: 'ON_CHANGE_VIEW', payload: { viewType } });
  };

  const onCloseUniqueListModal = () => {
    manageDialogs('isUniqueConstraintsListDialogVisible', false);
    refreshUniqueList(true);
    resetFilterState();
  };

  const onCloseConfigureWebformModal = () => manageDialogs('isConfigureWebformDialogVisible', false);

  const onCloseShowWebformConfigurationModal = () => manageDialogs('isShowWebformConfigurationDialogVisible', false);

  const onConfirmValidate = async () => {
    const action = 'DATASET_VALIDATE';
    actionsContext.testProcess(datasetId, action);
    try {
      await DatasetService.validate({ datasetId });
      notificationContext.add(
        {
          type: 'VALIDATE_DATA_INIT',
          content: {
            customContent: { origin: 'DESIGN' },
            dataflowId,
            dataflowName: designerState.dataflowName,
            datasetId,
            datasetName: designerState.datasetSchemaName,
            type: 'DESIGN'
          }
        },
        true
      );
      designerDispatch({ type: 'SET_PROGRESS_STEP_BAR', payload: { step: 1, currentStep: 2, isRunning: true } });
    } catch (error) {
      if (error.response.status === 423) {
        notificationContext.add({ type: 'GENERIC_BLOCKED_ERROR' }, true);
      } else {
        console.error('DatasetDesigner - onConfirmValidate.', error);
        notificationContext.add(
          {
            type: 'VALIDATE_DESIGN_DATA_ERROR',
            content: {
              customContent: { origin: 'DESIGN' },
              dataflowId,
              dataflowName: designerState.dataflowName,
              datasetId,
              datasetName: designerState.datasetSchemaName
            }
          },
          true
        );
      }
    }
  };

  const onConfirmValidateAsProvider = async providerId => {
    const action = 'DATASET_VALIDATE';
    actionsContext.testProcess(datasetId, action);
    try {
      await DatasetService.validateAsProvider({ datasetId, dataflowId, providerId });
      notificationContext.add(
        {
          type: 'VALIDATE_DATA_INIT',
          content: {
            customContent: { origin: 'DESIGN' },
            dataflowId,
            dataflowName: designerState.metaData?.dataflow?.name,
            datasetId,
            datasetName: designerState.datasetSchemaName,
            type: 'DESIGN'
          }
        },
        true
      );
      designerDispatch({
        type: 'CHANGE_DATASET_PROGRESS_BAR_STEP',
        payload: { step: 1, currentStep: 2, isRunning: true }
      });
    } catch (error) {
      if (error.response?.status === 423) {
        notificationContext.add({ type: 'GENERIC_BLOCKED_ERROR' }, true);
      } else {
        console.error('DatasetDesigner - onConfirmValidateAsProvider.', error);
        notificationContext.add(
          {
            type: 'VALIDATE_DESIGN_DATA_ERROR',
            content: {
              customContent: { datasetName: designerState.datasetSchemaName },
              dataflowId,
              dataflowName: designerState.metaData?.dataflow?.name,
              datasetId,
              datasetName: designerState.datasetSchemaName
            }
          },
          true
        );
      }
    }
  };

  const onConfirmDelete = async () => {
    const action = 'DATASET_DELETE';
    actionsContext.testProcess(datasetId, action);
    try {
      notificationContext.add({ type: 'DELETE_DATASET_DATA_INIT' });
      await DatasetService.deleteData({ datasetId, arePrefilledTablesDeleted });
      onResetDelete();
    } catch (error) {
      if (error.response.status === 423) {
        notificationContext.add({ type: 'GENERIC_BLOCKED_ERROR' }, true);
      } else {
        console.error('Dataset - onConfirmDelete.', error);
        notificationContext.add(
          {
            type: 'DATASET_SERVICE_DELETE_DATA_BY_ID_ERROR',
            content: {
              dataflowId,
              datasetId,
              dataflowName: designerState.dataflowName,
              datasetName: designerState.datasetSchemaName
            }
          },
          true
        );
      }
    }
  };

  const onHideDelete = () => {
    onResetDelete();
  };

  const onExportError = async exportNotification => {
    const {
      dataflow: { name: dataflowName },
      dataset: { name: datasetName }
    } = await getMetadata({ dataflowId, datasetId });

    notificationContext.add(
      {
        type: exportNotification,
        content: { dataflowName: dataflowName, datasetName: datasetName }
      },
      true
    );
  };

  const onExportDataExternalIntegration = async integrationId => {
    const action = 'DATASET_EXPORT';
    actionsContext.testProcess(datasetId, action);
    notificationContext.add({ type: 'EXTERNAL_EXPORT_DESIGN_INIT' });

    try {
      await DatasetService.exportDatasetDataExternal(datasetId, integrationId);
    } catch (error) {
      console.error('DatasetDesigner - onExportDataExternalIntegration.', error);
      notificationContext.add(
        {
          type: 'EXTERNAL_EXPORT_DESIGN_FAILED_EVENT',
          content: { dataflowId, datasetId, datasetName: designerState.datasetSchemaName }
        },
        true
      );
    }
  };

  const onExportDataInternalExtension = async fileType => {
    LocalUserStorageUtils.setPropertyToSessionStorage({
      isExportTab: true
    });

    const action = 'DATASET_EXPORT';
    actionsContext.testProcess(datasetId, action);
    notificationContext.add({ type: 'EXTERNAL_EXPORT_DESIGN_INIT' });
    try {
      if (designerState.bigData) {
        await DatasetService.exportDatasetDataDL(datasetId, fileType);
      } else {
        await DatasetService.exportDatasetData(datasetId, fileType);
      }
    } catch (error) {
      console.error('DatasetDesigner - onExportDataInternalExtension.', error);
      onExportError('EXPORT_DATA_BY_ID_ERROR');

      LocalUserStorageUtils.setPropertyToSessionStorage({
        isExportTab: false
      });
    }
  };

  useEffect(() => {
    if (snapshotState.isRestoring) {
      designerDispatch({
        type: 'SET_PROGRESS_STEP_BAR',
        payload: { step: 0, currentStep: 1, isRunning: true, completed: false, withError: false }
      });
    }
  }, [snapshotState.isRestoring]);

  useEffect(() => {
    const validationFinished = notificationContext.toShow.find(
      notification => notification.key === 'VALIDATION_FINISHED_EVENT'
    );
    if (validationFinished && validationFinished.content.datasetId?.toString() === datasetId.toString()) {
      onHighlightRefresh(true);
      designerDispatch({
        type: 'SET_PROGRESS_STEP_BAR',
        payload: { step: 1, currentStep: 2, isRunning: false, completed: false, withError: false }
      });
    }

    const validationFinishedWithError = notificationContext.toShow.find(notification =>
      ['IMPORT_DESIGN_DATASET_DATA_FAILED_EVENT', 'IMPORT_DESIGN_FAILED_EVENT'].includes(notification.key)
    );

    if (
      validationFinishedWithError &&
      validationFinishedWithError.content.datasetId?.toString() === datasetId.toString()
    ) {
      onHighlightRefresh(true);
      designerDispatch({
        type: 'SET_PROGRESS_STEP_BAR',
        payload: { step: 1, currentStep: 2, isRunning: false, completed: false, withError: false }
      });
    }
    const isImportFieldSchemaCompleted = notificationContext.toShow.some(
      notification => notification.key === 'IMPORT_FIELD_SCHEMA_COMPLETED_EVENT'
    );

    const isImportDataCompleted = notificationContext.toShow.some(
      notification => notification.key === 'IMPORT_DESIGN_COMPLETED_EVENT'
    );

    const isRestoreSnapshotDataCompleted = notificationContext.toShow.some(
      notification => notification.key === 'RESTORE_DATASET_SCHEMA_SNAPSHOT_COMPLETED_EVENT'
    );

    const isDeletedDataCompleted = notificationContext.toShow.some(
      notification => notification.key === 'DELETE_DATASET_SCHEMA_COMPLETED_EVENT'
    );

    if (isImportDataCompleted || isRestoreSnapshotDataCompleted || isDeletedDataCompleted) {
      onHighlightRefresh(true);
      designerDispatch({
        type: 'SET_PROGRESS_STEP_BAR',
        payload: { step: 1, currentStep: 2, isRunning: true, completed: false, withError: false }
      });
      snapshotDispatch({ type: 'SET_IS_RESTORING', payload: false });
    }

    if (isImportFieldSchemaCompleted) {
      window.location.reload();
    }
  }, [notificationContext]);

  const hasConversionNotification = list =>
    list?.some(notification =>
      [
        'ICEBERG_TO_PARQUET_CONVERSION_COMPLETED_EVENT',
        'PARQUET_TO_ICEBERG_CONVERSION_COMPLETED_EVENT',
        'ICEBERG_TO_PARQUET_CONVERSION_FAILED_EVENT',
        'PARQUET_TO_ICEBERG_CONVERSION_FAILED_EVENT',
        'PARQUET_TO_ICEBERG_FAILED_ACTIVE_JOBS_EVENT',
        'ICEBERG_TO_PARQUET_FAILED_ACTIVE_JOBS_EVENT',
        'ANOTHER_CONVERSION_IS_RUNNING_FAILED_EVENT',
        'PARQUET_TO_ICEBERG_FAILED_ACTIVE_EDITING_BY_OTHER_USER',
        'ICEBERG_TO_PARQUET_FAILED_ACTIVE_EDITING_BY_OTHER_USER'
      ].includes(notification.key)
    );

  useEffect(() => {
    if (hasConversionNotification(notificationContext.toShow)) {
      setIsLoadingIceberg(false);
      onGetIcebergTables();
      handleRefresh();
    }
  }, [notificationContext.toShow]);

  const onHighlightRefresh = value => designerDispatch({ type: 'HIGHLIGHT_REFRESH', payload: { value } });

  useCheckNotifications(
    [
      'CALL_FME_PROCESS_FAILED_EVENT',
      'DOWNLOAD_EXPORT_DATASET_FILE_ERROR',
      'DOWNLOAD_FME_FILE_ERROR',
      'EXPORT_DATA_BY_ID_ERROR',
      'EXPORT_DATASET_FILE_AUTOMATICALLY_DOWNLOAD',
      'EXPORT_TABLE_DATA_FILE_AUTOMATICALLY_DOWNLOAD',
      'EXPORT_DATASET_FILE_DOWNLOAD',
      'EXTERNAL_EXPORT_DESIGN_FAILED_EVENT',
      'DOWNLOAD_EXPORT_TABLE_DATA_FILE_ERROR'
    ],
    actionsContext.changeExportDatasetState,
    false
  );

  useCheckNotifications(
    ['AUTOMATICALLY_DOWNLOAD_QC_RULES_FILE', 'DOWNLOAD_QC_RULES_FILE_ERROR', 'DOWNLOAD_FILE_BAD_REQUEST_ERROR'],
    setIsDownloadingQCRules,
    false
  );

  useCheckNotifications(
    ['AUTOMATICALLY_DOWNLOAD_VALIDATIONS_FILE', 'DOWNLOAD_VALIDATIONS_FILE_ERROR', 'DOWNLOAD_FILE_BAD_REQUEST_ERROR'],
    setIsDownloadingValidations,
    false
  );

  useCheckNotifications(
    [
      'VALIDATE_RULES_COMPLETED_EVENT',
      'VALIDATE_ALL_RULES_COMPLETED_EVENT',
      'VALIDATE_RULES_ERROR_EVENT',
      'VALIDATE_QCS_ERROR_EVENT'
    ],
    setSqlValidationRunning,
    false
  );

  useCheckNotifications(
    ['VALIDATE_ALL_RULES_COMPLETED_EVENT', 'DISABLE_NAMES_TYPES_RULES_ERROR_EVENT', 'VALIDATE_ALL_QCS_ERROR_EVENT'],
    setAllSqlValidationRunning,
    false
  );

  useCheckNotifications(['PARQUET_TO_ICEBERG_CONVERSION_COMPLETED_EVENT'], () =>
    notificationContext.add({ type: 'YOU_ONLY_HAVE_LIMITED_TIME' }, true)
  );

  const onHideValidationsDialog = () => {
    if (validationContext.opener === 'validationsListDialog' && validationContext.reOpenOpener) {
      validationContext.onResetOpener();
    }
    manageDialogs('validationListDialogVisible', false);
  };

  const onResetDelete = () => {
    if (arePrefilledTablesDeleted) {
      designerDispatch({
        type: 'SET_ARE_PREFILLED_TABLES_DELETED',
        payload: { arePrefilledTablesDeleted: false }
      });
    }
  };

  const onKeyChange = event => {
    if (event.key === 'Escape') {
      designerDispatch({ type: 'ON_UPDATE_DESCRIPTION', payload: { value: designerState.initialDatasetDescription } });
    } else if (event.key === 'Enter') {
      event.preventDefault();
      onBlurDescription(event.target.value);
    }
  };

  const onUpdateTabs = data => {
    const parsedData = [];
    data.forEach(table => parsedData.push({ name: table.tableSchemaName, id: table.tableSchemaId }));
    designerDispatch({ type: 'ON_UPDATE_TABS', payload: { data: parsedData, tabs: data } });
  };

  const onLoadSchema = () => {
    onHighlightRefresh(false);

    try {
      setIsLoading(true);
      const getDatasetSchemaId = async () => {
        const dataset = await DatasetService.getSchema(dataflowId, datasetId);
        const tableSchemaList = [];
        dataset.tables.forEach(table => tableSchemaList.push({ name: table.tableSchemaName, id: table.tableSchemaId }));

        const datasetStatisticsDTO = await getStatisticsById(
          datasetId,
          dataset.tables.map(tableSchema => tableSchema.tableSchemaName)
        );

        setIsLoading(false);
        designerDispatch({
          type: 'GET_DATASET_DATA',
          payload: {
            availableInPublic: dataset.availableInPublic,
            datasetSchema: dataset,
            datasetStatistics: datasetStatisticsDTO,
            description: dataset.datasetSchemaDescription || '',
            levelErrorTypes: dataset.levelErrorTypes,
            previousWebform: dataset.webform,
            referenceDataset: dataset.referenceDataset,
            schemaId: dataset.datasetSchemaId,
            tables: dataset.tables,
            schemaTables: tableSchemaList,
            webform: dataset.webform
          }
        });
      };

      const getDatasetSchemas = async () => {
        const data = await DataflowService.getSchemas(dataflowId);
        designerDispatch({ type: 'LOAD_DATASET_SCHEMAS', payload: { schemas: data } });
      };

      getDatasetSchemaId();
      getDatasetSchemas();
    } catch (error) {
      console.error('DatasetDesigner - onLoadSchema.', error);
    }
  };

  const onLoadTableData = hasData => designerDispatch({ type: 'SET_DATASET_HAS_DATA', payload: { hasData } });

  const onHideSelectGroupedValidation = () =>
    designerDispatch({
      type: 'SET_DATAVIEWER_GROUPED_OPTIONS',
      payload: {
        ...dataViewerOptions,
        isGroupedValidationDeleted: true,
        isGroupedValidationSelected: false,
        selectedRuleId: '',
        selectedRuleLevelError: '',
        selectedRuleMessage: '',
        selectedShortCode: ''
      }
    });

  const onSelectValidation = (
    tableSchemaId,
    selectedRuleId = '',
    selectedShortCode = '',
    selectedRuleMessage = '',
    selectedRuleLevelError = ''
  ) => {
    designerDispatch({
      type: 'SET_DATAVIEWER_GROUPED_OPTIONS',
      payload: {
        ...dataViewerOptions,
        isGroupedValidationDeleted: false,
        isGroupedValidationSelected: true,
        selectedRuleId,
        selectedRuleLevelError,
        selectedRuleMessage,
        selectedShortCode,
        selectedTableSchemaId: tableSchemaId,
        tableSchemaId
      }
    });
  };

  const onTabChange = table =>
    designerDispatch({
      type: 'SET_DATAVIEWER_OPTIONS',
      payload: {
        ...dataViewerOptions,
        tableSchemaId: table.tableSchemaId
      }
    });

  const onUpdateData = () => {
    designerDispatch({ type: 'ON_UPDATE_DATA', payload: { isUpdated: !designerState.isDataUpdated } });
  };

  const onUpdateDescription = async description => {
    try {
      const descriptionObject = { description: description };
      await DatasetService.updateDatasetDesign(datasetId, descriptionObject);
    } catch (error) {
      console.error('DatasetDesigner - onUpdateDescription.', error);
    }
  };

  const onUpdateWebform = async () => {
    try {
      const webformObject = { webform: { name: designerState.selectedWebform.value } };
      await DatasetService.updateDatasetDesign(datasetId, webformObject);
      onLoadSchema();
    } catch (error) {
      console.error('DatasetDesigner - onUpdateWebform.', error);
    } finally {
      onCloseConfigureWebformModal();
    }
  };

  const onUpdateTable = tables => designerDispatch({ type: 'ON_UPDATE_TABLES', payload: { tables } });

  const onUpdateSchema = schema => designerDispatch({ type: 'ON_UPDATE_SCHEMA', payload: { schema } });

  const onUpload = async e => {
    try {
      manageDialogs('isImportDatasetDialogVisible', false);
      setSelectedCustomImportIntegration({ id: null, name: null });

      const action = 'DATASET_IMPORT';
      const fileName = uploadingFileName || e?.files?.[0]?.name || ' ';
      actionsContext.testProcess(datasetId, action);

      if (!designerState.bigData) {
        const {
          dataflow: { name: dataflowName },
          dataset: { name: datasetName }
        } = await MetadataUtils.getMetadata({ dataflowId, datasetId });

        notificationContext.add(
          {
            type: 'DATASET_DATA_LOADING_INIT',
            content: {
              customContent: {
                datasetLoading: resourcesContext.messages['datasetLoading'],
                datasetLoadingMessage: resourcesContext.messages['datasetLoadingMessage'],
                title: TextUtils.ellipsis(datasetName, config.notifications.STRING_LENGTH_MAX)
              },
              dataflowName,
              datasetName,
              fileName
            }
          },
          true
        );
      }
      designerDispatch({ type: 'SET_PROGRESS_STEP_BAR', payload: { step: 0, currentStep: 1, isRunning: true } });
    } catch (error) {
      console.error('DatasetDesigner - onUpload.', error);
      notificationContext.add(
        {
          type: 'EXTERNAL_IMPORT_DESIGN_FAILED_EVENT',
          content: { dataflowName: designerState.dataflowName, datasetName: designerState.datasetSchemaName }
        },
        true
      );
    }
  };

  const cleanImportOtherSystemsDialog = () => {
    designerDispatch({ type: 'SET_REPLACE_DATA', payload: { value: false } });
    manageDialogs('isImportOtherSystemsDialogVisible', false);
  };

  const onImportDatasetError = async ({ xhr }) => {
    if (xhr.status === 400) {
      notificationContext.add(
        {
          type: 'IMPORT_DESIGN_BAD_REQUEST_ERROR',
          content: {
            dataflowId,
            datasetId,
            datasetName: designerState.datasetSchemaName
          }
        },
        true
      );
    }
    if (xhr.status === 423) {
      notificationContext.add(
        {
          type: 'GENERIC_BLOCKED_ERROR',
          content: {
            dataflowId,
            datasetId,
            datasetName: designerState.datasetSchemaName
          }
        },
        true
      );
    }
  };

  const onImportOtherSystems = async () => {
    try {
      cleanImportOtherSystemsDialog();
      await IntegrationService.runIntegration(selectedCustomImportIntegration.id, datasetId, designerState.replaceData);
      const {
        dataflow: { name: dataflowName },
        dataset: { name: datasetName }
      } = await MetadataUtils.getMetadata({ dataflowId, datasetId });
      notificationContext.add({
        type: 'DATASET_IMPORT_INIT',
        content: { dataflowId, datasetId, dataflowName, datasetName }
      });
    } catch (error) {
      if (error.response.status === 423) {
        notificationContext.add({ type: 'GENERIC_BLOCKED_ERROR' }, true);
      } else {
        console.error('DatasetDesigner - onImportOtherSystems.', error);
        notificationContext.add(
          {
            type: 'EXTERNAL_IMPORT_DESIGN_FROM_OTHER_SYSTEM_FAILED_EVENT',
            content: { dataflowName: designerState.dataflowName, datasetName: designerState.datasetSchemaName }
          },
          true
        );
      }
    }
  };

  const onChangeImportDialogVisibility = isVisible => manageDialogs('isImportDatasetDialogVisible', isVisible);

  function handleRefresh() {
    getEditingStatus();
    onLoadSchema();
    getTableImportedMetadata();
  }

  const validateQcRules = async () => {
    setSqlValidationRunning(true);
    try {
      notificationContext.add(
        {
          type: 'VALIDATE_QCS_INIT',
          content: {
            customContent: { origin: 'DESIGN' },
            dataflowId,
            dataflowName: designerState.dataflowName,
            datasetId,
            datasetName: designerState.datasetSchemaName,
            type: 'DESIGN'
          }
        },
        true
      );
      await DatasetService.validateSqlRules(datasetId, designerState.datasetSchemaId);
    } catch (error) {
      console.error('DatasetDesigner - validateQcRules.', error);
      notificationContext.add(
        {
          type: 'VALIDATE_QCS_ERROR_EVENT',
          content: {
            customContent: { origin: 'DESIGN' },
            dataflowId,
            dataflowName: designerState.dataflowName,
            datasetId,
            datasetName: designerState.datasetSchemaName,
            type: 'DESIGN'
          }
        },
        true
      );
    }
  };

  const validateAllQcRules = async () => {
    setAllSqlValidationRunning(true);
    try {
      notificationContext.add(
        {
          type: 'VALIDATE_ALL_QCS_INIT',
          content: {
            customContent: { origin: 'DESIGN' },
            dataflowId,
            dataflowName: designerState.dataflowName,
            datasetId,
            datasetName: designerState.datasetSchemaName,
            type: 'DESIGN'
          }
        },
        true
      );
      await DatasetService.validateAllSql(datasetId);
    } catch (error) {
      console.error('DatasetDesigner - validateAllQcRules.', error);
      notificationContext.add(
        {
          type: 'VALIDATE_ALL_QCS_ERROR_EVENT',
          content: {
            customContent: { origin: 'DESIGN' },
            dataflowId,
            dataflowName: designerState.dataflowName,
            datasetId,
            datasetName: designerState.datasetSchemaName,
            type: 'DESIGN'
          }
        },
        true
      );
    }
  };

  const setIsHistoryDialogVisible = isHistoryDialogVisible => {
    designerDispatch({
      type: 'SET_IS_HISTORY_DIALOG_VISIBLE',
      payload: isHistoryDialogVisible
    });
  };

  const onCloseHistoryDialog = () => {
    setIsHistoryDialogVisible(false);
  };

  const toggleEditMode = async () => {
    if (editingStatus?.isEditing) {
      try {
        await DatasetService.disableEditing({ datasetId });
      } catch (error) {
        console.error('Dataset - toggleEditMode.', error);
      } finally {
        handleRefresh();
      }
    } else {
      try {
        await DatasetService.enableEditing({ datasetId });
        notificationContext.add({ type: 'YOU_ONLY_HAVE_LIMITED_TIME' }, true);
      } catch (error) {
        console.error('Dataset - toggleEditMode.', error);
      } finally {
        handleRefresh();
      }
    }
  };

  const convertHelper = async () => {
    setIsLoadingIceberg(true);
    if (isIcebergCreated) {
      await DatasetService.convertIcebergsToParquets({ dataflowId, datasetId });
    } else {
      await DatasetService.convertParquetsToIcebergs({ dataflowId, datasetId });
    }
    setIsIcebergCreated(!isIcebergCreated);
  };

  const getSubtitle = () => {
    let subtitle = designerState.sncData
      ? designerState.bigData
        ? TextUtils.parseText(resourcesContext.messages['sncBigDataDataflowNamed'], {
            name: designerState.dataflowName
          })
        : TextUtils.parseText(resourcesContext.messages['sncCitusDataflowNamed'], { name: designerState.dataflowName })
      : designerState.bigData
      ? TextUtils.parseText(resourcesContext.messages['bigDataDataflowNamed'], {
          name: designerState.dataflowName
        })
      : designerState.dataflowName;

    if (designerState.metaData?.dataflow?.deleted) {
      const deletedAt = dayjs(designerState.metaData?.dataflow.deletedAt).format(userContext.userProps.dateFormat);
      subtitle += ` (${TextUtils.parseText(resourcesContext.messages['willBeDeleted'], { deletedAt })})`;
    }

    return subtitle;
  };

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

  const renderQCsHistoryButton = () => {
    if (isDataflowOpen) {
      return (
        <span data-for="qcHistoryTooltip" data-tip>
          <Button
            className={`p-button-secondary ${designerState.hasQCsHistory ? 'p-button-animated-blink' : ''}`}
            disabled={!designerState.hasQCsHistory}
            icon="info"
            label={resourcesContext.messages['allQCsHistoryBtn']}
            onClick={() => setIsHistoryDialogVisible(true)}
          />
        </span>
      );
    }
  };

  const renderQCsHistoryButtonTooltip = () => {
    if (!designerState.hasQCsHistory) {
      return (
        <ReactTooltip border effect="solid" id="qcHistoryTooltip" place="top">
          {resourcesContext.messages['genericQCsHistoryButtonTooltip']}
        </ReactTooltip>
      );
    }
  };
  const renderActionButtonsValidationDialog = (
    <div className={styles.qcDialogFooterWrapper}>
      {renderQCsHistoryButton()}
      {renderQCsHistoryButtonTooltip()}
      {!(isAdmin && (!isCustodian || !isDataflowCustodian)) && (
        <>
          <Button
            className="p-button-secondary p-button-animated-blink"
            disabled={designerState.isDownloadingQCRules}
            icon={designerState.isDownloadingQCRules ? 'spinnerAnimate' : 'export'}
            label={resourcesContext.messages['downloadQCsButtonLabel']}
            onClick={() => onDownloadQCRules()}
          />
          <Button
            className="p-button-animated-blink"
            icon="plus"
            label={resourcesContext.messages['createFieldValidationBtn']}
            onClick={() => validationContext.onOpenModalFromOpener('field', 'validationsListDialog')}
          />
          <Button
            className="p-button-animated-blink"
            icon="plus"
            label={resourcesContext.messages['createRowValidationBtn']}
            onClick={() => validationContext.onOpenModalFromOpener('row', 'validationsListDialog')}
          />
          <Button
            className="p-button-animated-blink"
            icon="plus"
            label={resourcesContext.messages['createTableValidationBtn']}
            onClick={() => validationContext.onOpenModalFromOpener('dataset', 'validationsListDialog')}
          />
          {!isDataflowOpen && (
            <Button
              className="p-button-animated-blink"
              icon="bars"
              label={resourcesContext.messages['setSeverityBtn']}
              onClick={() => setIsQcSeverityDialogVisible(true)}
            />
          )}
          <Button
            className={`p-button-secondary p-button-animated-blink ${styles.buttonAlignRight}`}
            disabled={allSqlValidationRunning}
            icon={allSqlValidationRunning ? 'spinnerAnimate' : 'check'}
            label={resourcesContext.messages['validateAllSqlRulesBtn']}
            onClick={validateAllQcRules}
            tooltip={resourcesContext.messages['validateAllRulesBtnTootip']}
            tooltipOptions={{ position: 'top' }}
          />
          <Button
            className={`p-button-secondary p-button-animated-blink p-button-right-aligned`}
            disabled={sqlValidationRunning}
            icon={sqlValidationRunning ? 'spinnerAnimate' : 'check'}
            label={resourcesContext.messages['validateSqlRulesBtn']}
            onClick={validateQcRules}
            tooltip={resourcesContext.messages['validateRulesBtnTootip']}
            tooltipOptions={{ position: 'top' }}
          />
        </>
      )}
      <Button
        className={`p-button-secondary p-button-animated-blink p-button-right-aligned ${
          isAdmin && (!isCustodian || !isDataflowCustodian) ? styles.adminCloseButton : styles.closeButton
        }`}
        icon="cancel"
        label={resourcesContext.messages['close']}
        onClick={onHideValidationsDialog}
      />
    </div>
  );

  const renderImportOtherSystemsFooter = (
    <Fragment>
      <Button
        className="p-button-animated-blink"
        icon="check"
        label={resourcesContext.messages['import']}
        onClick={() => onImportOtherSystems()}
      />
      <Button
        className="p-button-secondary button-right-aligned"
        icon="cancel"
        label={resourcesContext.messages['cancel']}
        onClick={() => cleanImportOtherSystemsDialog()}
      />
    </Fragment>
  );

  function setIsDownloadingQCRules(isDownloadingQCRules) {
    designerDispatch({ type: 'SET_IS_DOWNLOADING_QC_RULES', payload: { isDownloadingQCRules } });
  }

  function setIsDownloadingValidations(isDownloadingValidations) {
    designerDispatch({ type: 'SET_IS_DOWNLOADING_VALIDATIONS', payload: { isDownloadingValidations } });
  }

  function setIsDownloadingWebform(isDownloadingWebform) {
    designerDispatch({ type: 'SET_IS_DOWNLOADING_WEBFORM', payload: { isDownloadingWebform } });
  }

  function setIsValidationsTabularView(isValidationsTabularView) {
    designerDispatch({ type: 'SET_IS_VALIDATIONS_TABULAR_VIEW', payload: { isValidationsTabularView } });
  }

  const onDownloadQCRules = async () => {
    setIsDownloadingQCRules(true);

    try {
      await ValidationService.generateQCRulesFile(datasetId);
      notificationContext.add({ type: 'DOWNLOAD_QC_RULES_START' });
    } catch (error) {
      if (error.response?.status === 400) {
        notificationContext.add({ type: 'DOWNLOAD_FILE_BAD_REQUEST_ERROR' }, true);
      } else {
        notificationContext.add({ type: 'GENERATE_QC_RULES_FILE_ERROR' }, true);
      }
      setIsDownloadingQCRules(false);
    }
  };

  const onDownloadValidations = async () => {
    setIsDownloadingValidations(true);
    try {
      await ValidationService.generateShowValidationsFile({ datasetId });
      notificationContext.add({ type: 'DOWNLOAD_VALIDATIONS_START' });
    } catch (error) {
      console.error('DatasetDesigner - onDownloadValidations.', error);
      if (error.response?.status === 400) {
        notificationContext.add({ type: 'DOWNLOAD_FILE_BAD_REQUEST_ERROR' }, true);
      } else {
        notificationContext.add({ type: 'DOWNLOAD_VALIDATIONS_ERROR' }, true);
      }
      setIsDownloadingValidations(false);
    }
  };

  const onDownloadWebform = async () => {
    setIsDownloadingWebform(true);

    const webform = webformOptions.find(option => option.name === designerState.webform?.name);

    try {
      const { data } = await WebformService.download(webform.id);

      if (!isNil(data)) {
        DownloadFile(data, `${webform.name}.json`);
      }

      setIsDownloadingWebform(false);
    } catch (error) {
      setIsDownloadingWebform(false);
      console.error('ManageWebforms - onDownload.', error);
      notificationContext.add({ type: 'DOWNLOAD_WEBFORM_CONFIGURATION_ERROR' }, true);
    }
  };

  const renderValidationsFooter = (
    <div className={styles.validationsFooter}>
      <Button
        className="p-button-secondary p-button-animated-blink p-button-right-aligned"
        disabled={designerState.isDownloadingValidations}
        icon={designerState.isDownloadingValidations ? 'spinnerAnimate' : 'export'}
        label={resourcesContext.messages['downloadValidationsButtonLabel']}
        onClick={onDownloadValidations}
      />
      <Button
        className="p-button-secondary p-button-animated-blink p-button-right-aligned"
        icon="cancel"
        label={resourcesContext.messages['close']}
        onClick={() => manageDialogs('isValidationViewerVisible', false)}
      />
    </div>
  );

  const switchToTabularData = () => {
    designerDispatch({
      type: 'SET_VIEW_MODE',
      payload: { value: 'tabularData' }
    });
    setIsValidationsTabularView(true);
  };

  const renderSwitchView = () => {
    const viewModes = [
      { key: 'design', label: resourcesContext.messages['designView'] },
      { key: 'tabularData', label: resourcesContext.messages['tabularDataView'] }
    ];

    if (!isNil(designerState?.webform?.name) && !isDataflowOpen && !isDesignDatasetEditorRead) {
      viewModes.push({ key: 'webform', label: resourcesContext.messages['webform'] });
    }

    return (
      <div className={styles.switchDivInput}>
        <div className={`${styles.switchDiv} datasetSchema-switchDesignToData-help-step`}>
          <TabularSwitch
            elements={viewModes}
            onChange={switchView => {
              onChangeView(switchView);
              changeMode(switchView);
            }}
            value={selectedView}
          />
        </div>
      </div>
    );
  };

  const renderUniqueConstraintsDialog = () =>
    designerState.isUniqueConstraintsListDialogVisible && (
      <Dialog
        footer={renderUniqueConstraintsFooter}
        header={resourcesContext.messages['uniqueConstraints']}
        onHide={onCloseUniqueListModal}
        style={{ width: '70%' }}
        visible={designerState.isUniqueConstraintsListDialogVisible}>
        <UniqueConstraints
          dataflowId={dataflowId}
          designerState={designerState}
          getManageUniqueConstraint={manageUniqueConstraint}
          getUniques={getUniqueConstraintsList}
          manageDialogs={manageDialogs}
          needsRefresh={needsRefreshUnique}
          refreshList={refreshUniqueList}
          setConstraintManagingId={setConstraintManagingId}
          setIsDuplicatedToManageUnique={setIsDuplicatedToManageUnique}
          setIsUniqueConstraintCreating={setIsUniqueConstraintCreating}
          setIsUniqueConstraintUpdating={setIsUniqueConstraintUpdating}
        />
      </Dialog>
    );

  const renderConfigureWebformFooter = (
    <div className={!isDataflowOpen && styles.configureWebformFooter}>
      <Button
        className="p-button-secondary p-button-animated-blink p-button-right-aligned"
        disabled={
          designerState.isDownloadingWebform ||
          isEmpty(designerState?.webform?.name) ||
          isUndefined(webformOptions.find(option => option.name === designerState.webform?.name)) ||
          (!isUndefined(designerState.selectedWebform) &&
            designerState?.selectedWebform?.value !== designerState?.webform?.name)
        }
        icon={designerState.isDownloadingWebform ? 'spinnerAnimate' : 'export'}
        label={resourcesContext.messages['downloadWebform']}
        onClick={onDownloadWebform}
      />
      {!isDataflowOpen && (
        <Button
          className={`${
            !isUndefined(designerState.selectedWebform) &&
            designerState?.selectedWebform?.value !== designerState?.webform?.value &&
            'p-button-animated-blink'
          } ${styles.saveButton}`}
          disabled={
            isUndefined(designerState.selectedWebform) ||
            designerState?.selectedWebform?.value === designerState?.webform?.name
          }
          icon="check"
          label={resourcesContext.messages['save']}
          onClick={() => {
            onUpdateWebform();
            if (isNil(designerState?.selectedWebform?.value)) {
              changeMode('design');
            }
          }}
        />
      )}
    </div>
  );

  const renderUniqueConstraintsFooter = (
    <Fragment>
      <div className="p-toolbar-group-left">
        <Button
          className="p-button-animated-blink"
          icon="plus"
          label={resourcesContext.messages['addUniqueConstraint']}
          onClick={() => manageDialogs('isManageUniqueConstraintDialogVisible', true)}
        />
      </div>
      <Button
        className="p-button-secondary p-button-animated-blink p-button-right-aligned"
        icon="cancel"
        label={resourcesContext.messages['close']}
        onClick={onCloseUniqueListModal}
      />
    </Fragment>
  );

  const setIsDuplicatedToManageUnique = value =>
    designerDispatch({ type: 'UPDATED_IS_DUPLICATED', payload: { value } });

  const setConstraintManagingId = constraintManagingId =>
    designerDispatch({ type: 'SET_CONSTRAINT_MANAGING_ID', payload: { constraintManagingId } });

  const setIsUniqueConstraintCreating = isUniqueConstraintCreatingValue =>
    designerDispatch({ type: 'SET_IS_CONSTRAINT_CREATING', payload: { isUniqueConstraintCreatingValue } });

  const setIsUniqueConstraintUpdating = isUniqueConstraintUpdatingValue =>
    designerDispatch({ type: 'SET_IS_CONSTRAINT_UPDATING', payload: { isUniqueConstraintUpdatingValue } });

  const setHasQCsHistory = hasQCsHistory =>
    designerDispatch({ type: 'SET_HAS_QCS_HISTORY', payload: { hasQCsHistory } });

  const handleSeverityUpdate = newSeverity => {
    setAutomaticQCsDefaultLevelError(newSeverity);
  };

  const validationsListDialog = () => {
    if (designerState.validationListDialogVisible) {
      return (
        <Dialog
          footer={renderActionButtonsValidationDialog}
          header={resourcesContext.messages['qcRules']}
          onHide={() => onHideValidationsDialog()}
          style={{ width: '90%' }}
          visible={designerState.validationListDialogVisible}>
          <QCList
            dataflowId={dataflowId}
            dataset={designerState.metaData.dataset}
            datasetSchemaAllTables={datasetSchemaAllTables}
            datasetSchemaId={designerState.datasetSchemaId}
            isAdmin={isAdmin}
            isCustodian={isCustodian}
            isDataflowCustodian={isDataflowCustodian}
            isDataflowOpen={isDataflowOpen}
            isDatasetDesigner
            setAutomaticQCsDefaultLevelError={setAutomaticQCsDefaultLevelError}
            setHasQCsHistory={setHasQCsHistory}
          />
        </Dialog>
      );
    }
  };

  const deletePrefilledDataCheckbox = (
    <div className={styles.checkboxWrapper}>
      <Checkbox
        ariaLabelledBy="arePrefilledTablesDeleted"
        checked={arePrefilledTablesDeleted}
        id="arePrefilledTablesDeleted"
        inputId="arePrefilledTablesDeleted"
        onChange={() =>
          designerDispatch({
            type: 'SET_ARE_PREFILLED_TABLES_DELETED',
            payload: { arePrefilledTablesDeleted: !arePrefilledTablesDeleted }
          })
        }
        role="checkbox"
      />
      <label htmlFor="arePrefilledTablesDeletedCheckbox">
        <span
          onClick={() =>
            designerDispatch({
              type: 'SET_ARE_PREFILLED_TABLES_DELETED',
              payload: { arePrefilledTablesDeleted: !arePrefilledTablesDeleted }
            })
          }>
          {resourcesContext.messages['arePrefilledTablesDeletedCheckboxLabel']}
        </span>
      </label>
    </div>
  );

  const sortedWebformOptions = useMemo(() => {
    if (!webformOptions?.length) return [];
    const [notSelected, ...rest] = webformOptions;
    const sorted = rest.sort((a, b) => (a.label || '').toLowerCase().localeCompare((b.label || '').toLowerCase()));
    return [notSelected, ...sorted];
  }, [webformOptions]);

  const renderWebformOptionsContent = () => {
    const webform = webformOptions.find(option => option.name === designerState.webform?.name);
    if (webformOptionsLoadingStatus === 'pending') return <Spinner style={{ top: 0 }} />;

    return (
      <Fragment>
        <div className={styles.titleWrapper}>{resourcesContext.messages['configureWebformMessage']}</div>
        <Dropdown
          appendTo={document.body}
          ariaLabel={'configureWebform'}
          className={styles.webformDropdown}
          filter
          inputId="configureWebformDropDown"
          onChange={e =>
            designerDispatch({ type: 'SET_SELECTED_WEBFORM', payload: { selectedWebform: e.target.value } })
          }
          optionLabel="label"
          options={sortedWebformOptions}
          placeholder={resourcesContext.messages['configureWebformPlaceholder']}
          showFilterClear
          value={designerState.selectedWebform || webform}
        />
      </Fragment>
    );
  };

  const layout = children => (
    <MainLayout bigData={designerState.bigData}>
      <div className="rep-container">{children}</div>
    </MainLayout>
  );

  if (designerState.isLoading) return layout(<Spinner />);
  if (isLoadingIceberg)
    return layout(
      <div style={{ top: 0, margin: '1rem' }}>
        <Spinner style={{ top: 0, margin: '1rem' }} />
        <p style={{ position: 'absolute', left: '50%', transform: 'translateX(-50%)', margin: 0 }}>
          {resourcesContext.messages['tablesAreBeingConverted']}
        </p>
      </div>
    );

  const renderEditorMessage = () => {
    if (editingStatus?.isEditing) {
      return (
        <div className={styles.editorMessage} role="alert">
          <i className={`pi pi-info-circle ${styles.infoIcon}`} />
          <span
            dangerouslySetInnerHTML={{
              __html: TextUtils.parseText(resourcesContext.messages['editorMessage'], {
                editor: editingStatus?.editor
              })
            }}></span>
        </div>
      );
    }
    return null;
  };

  return layout(
    <SnapshotContext.Provider
      value={{
        isSnapshotsBarVisible: isSnapshotsBarVisible,
        setIsSnapshotsBarVisible: setIsSnapshotsBarVisible,
        snapshotDispatch: snapshotDispatch,
        snapshotState: snapshotState
      }}>
      <div className={styles.noScrollDatasetDesigner}>
        <Title
          ariaLabelledBy={designerState.datasetSchemaName}
          icon="pencilRuler"
          iconSize="3.4rem"
          subtitle={getSubtitle()}
          title={`${resourcesContext.messages['datasetSchema']}: ${designerState.datasetSchemaName}`}
        />
        <h4 className={styles.descriptionLabel}>
          {resourcesContext.messages['newDatasetSchemaDescriptionPlaceHolder']}
        </h4>
        <div className={styles.editorMessageWrapper}>{renderEditorMessage()}</div>
        <div className={styles.ButtonsBar}>
          <div className={styles.datasetDescriptionRow}>
            <InputTextarea
              className={`${styles.datasetDescription} datasetSchema-metadata-help-step`}
              collapsedHeight={75}
              disabled={isDataflowOpen || isDesignDatasetEditorRead}
              id="datasetDescription"
              key="datasetDescription"
              onBlur={e => onBlurDescription(e.target.value)}
              onChange={e => designerDispatch({ type: 'ON_UPDATE_DESCRIPTION', payload: { value: e.target.value } })}
              onFocus={e =>
                designerDispatch({ type: 'INITIAL_DATASET_DESCRIPTION', payload: { value: e.target.value } })
              }
              onKeyDown={e => onKeyChange(e)}
              placeholder={resourcesContext.messages['newDatasetSchemaDescriptionPlaceHolder']}
              value={datasetDescription}
            />
            <CharacterCounter
              currentLength={datasetDescription.length}
              maxLength={config.DESCRIPTION_MAX_LENGTH}
              style={{ position: 'relative', right: '75px', top: '52px' }}
            />
            <div className={styles.datasetConfigurationButtons}>
              <div>
                <Checkbox
                  ariaLabelledBy="reference_dataset_label"
                  checked={designerState.referenceDataset}
                  disabled={isDesignDatasetEditorRead || isDataflowOpen || isReferenceDataset}
                  id="reference_dataset"
                  inputId="reference_dataset_checkbox"
                  onChange={e => onChangeReferenceDataset(e.checked)}
                  role="checkbox"
                />
                <label
                  id="reference_dataset_label"
                  onClick={() => {
                    if (!isDesignDatasetEditorRead && !isDataflowOpen && !isReferenceDataset) {
                      designerDispatch({
                        type: 'SET_REFERENCE_DATASET',
                        payload: !designerState.referenceDataset
                      });
                      onChangeReferenceDataset(!designerState.referenceDataset);
                    }
                  }}
                  style={{
                    color: 'var(--main-font-color)',
                    cursor: isDesignDatasetEditorRead || isDataflowOpen ? 'default' : 'pointer',
                    fontSize: '10pt',
                    fontWeight: 'bold',
                    marginLeft: '6px',
                    marginRight: '6px',
                    opacity: isDesignDatasetEditorRead || isDataflowOpen ? 0.5 : 1
                  }}>
                  {resourcesContext.messages['referenceDataset']}
                </label>
              </div>
              {!TextUtils.areEquals(designerState.dataflowType, config.dataflowType.BUSINESS.value) && (
                <div>
                  <Checkbox
                    ariaLabelledBy="available_in_public_view_label"
                    checked={designerState.sncData ? false : designerState.availableInPublic}
                    disabled={isDesignDatasetEditorRead || !!designerState.sncData}
                    id="available_in_public_view"
                    inputId="available_in_public_view_checkbox"
                    onChange={e => onChangeAvailableInPublicView(e.checked)}
                    role="checkbox"
                  />
                  <label
                    id="available_in_public_view_label"
                    onClick={() => {
                      if (!isDesignDatasetEditorRead && !designerState.sncData) {
                        designerDispatch({
                          type: 'SET_AVAILABLE_PUBLIC_VIEW',
                          payload: !designerState.availableInPublic
                        });
                        onChangeAvailableInPublicView(!designerState.availableInPublic);
                      }
                    }}
                    style={{
                      color: 'var(--main-font-color)',
                      cursor: isDesignDatasetEditorRead || designerState.sncData ? 'default' : 'pointer',
                      fontSize: '10pt',
                      fontWeight: 'bold',
                      marginLeft: '6px',
                      marginRight: '6px',
                      opacity: isDesignDatasetEditorRead || designerState.sncData ? 0.5 : 1
                    }}>
                    {resourcesContext.messages['availableInPublicView']}
                  </label>
                </div>
              )}
              {!isDataflowOpen && (
                <Button
                  className={`p-button-secondary ${
                    !isDesignDatasetEditorRead && !designerState.referenceDataset ? 'p-button-animated-blink' : null
                  } datasetSchema-uniques-help-step`}
                  disabled={isDesignDatasetEditorRead || designerState.referenceDataset}
                  icon="table"
                  label={resourcesContext.messages['configureWebform']}
                  onClick={() => manageDialogs('isConfigureWebformDialogVisible', true)}
                />
              )}
              {isDataflowOpen && (
                <Button
                  className={`p-button-secondary ${
                    !isDesignDatasetEditorRead && !designerState.referenceDataset ? 'p-button-animated-blink' : null
                  } datasetSchema-uniques-help-step`}
                  disabled={!designerState.webform?.name || isDesignDatasetEditorRead || designerState.referenceDataset}
                  icon="table"
                  label={resourcesContext.messages['showWebformConfiguration']}
                  onClick={() => manageDialogs('isShowWebformConfigurationDialogVisible', true)}
                />
              )}
              <Button
                className={styles.openWebformButton}
                disabled={
                  (editingStatus?.isEditing && editingStatus?.editor !== userName) ||
                  (isAdmin && (!isCustodian || !isDataflowCustodian)) ||
                  isDataflowOpen ||
                  isLoadingIceberg ||
                  noEditableCheck
                }
                helpClassName={!editingStatus?.isEditing ? 'p-button-reverse' : 'p-button-copy'}
                icon={!editingStatus?.isEditing ? 'lock' : 'unlock'}
                isLoading={isLoadingIceberg}
                key={isIcebergCreated}
                label={
                  !editingStatus?.isEditing
                    ? resourcesContext.messages['enableEdit']
                    : resourcesContext.messages['disableEdit']
                }
                onClick={() => (designerState?.bigData ? convertHelper() : toggleEditMode())}
              />
            </div>
          </div>
          <Toolbar>
            <div className="p-toolbar-group-left">
              <Button
                className={`p-button-rounded p-button-secondary ${
                  !isDataflowOpen && !isDesignDatasetEditorRead ? 'p-button-animated-blink' : null
                }`}
                disabled={
                  (isAdmin && (!isCustodian || !isDataflowCustodian)) ||
                  isDataflowOpen ||
                  isDesignDatasetEditorRead ||
                  editingStatus?.isEditing ||
                  actionsContext.isInProgress
                }
                icon={
                  actionsContext.isInProgress && actionsContext.importDatasetProcessing ? 'spinnerAnimate' : 'import'
                }
                label={
                  actionsContext.isInProgress && actionsContext.importDatasetProcessing
                    ? resourcesContext.messages['importInProgress']
                    : resourcesContext.messages['importDataset']
                }
                onClick={event => importMenuRef.current.show(event)}
              />
              <Menu
                className={styles.menuWrapper}
                id="importDatasetMenu"
                model={designerState.importButtonsList}
                popup={true}
                ref={importMenuRef}
              />
              <Button
                className={`p-button-rounded p-button-secondary-transparent ${
                  !isDataflowOpen && !isDesignDatasetEditorRead ? 'p-button-animated-blink' : null
                }`}
                disabled={
                  isDataflowOpen || isDesignDatasetEditorRead || editingStatus?.isEditing || actionsContext.isInProgress
                }
                icon={
                  actionsContext.isInProgress && actionsContext.exportDatasetProcessing ? 'spinnerAnimate' : 'export'
                }
                id="buttonExportDataset"
                label={
                  actionsContext.isInProgress && actionsContext.exportDatasetProcessing
                    ? resourcesContext.messages['exportInProgress']
                    : resourcesContext.messages['exportDataset']
                }
                onClick={event => exportMenuRef.current.show(event)}
              />
              <Menu
                className={styles.menuWrapper}
                id="exportDatasetMenu"
                model={designerState.exportButtonsList}
                popup={true}
                ref={exportMenuRef}
              />
              <DatasetDeleteDataDialog
                disabled={
                  (isAdmin && (!isCustodian || !isDataflowCustodian)) ||
                  editingStatus?.isEditing ||
                  actionsContext.isInProgress
                }
                icon={
                  actionsContext.isInProgress && actionsContext.deleteDatasetProcessing ? 'spinnerAnimate' : 'trash'
                }
                label={
                  actionsContext.isInProgress && actionsContext.deleteDatasetProcessing
                    ? resourcesContext.messages['deleteInProgress']
                    : resourcesContext.messages['deleteDatasetData']
                }
                onConfirmDelete={onConfirmDelete}
                onHideDelete={onHideDelete}>
                {deletePrefilledDataCheckbox}
              </DatasetDeleteDataDialog>
            </div>
            <div className="p-toolbar-group-right">
              <Button
                className="p-button-rounded p-button-secondary-transparent p-button-animated-blink"
                icon="openFolder"
                label={resourcesContext.messages['importedFiles']}
                onClick={() => designerDispatch({ type: 'TOGGLE_IMPORTED_FILES_VIEW', payload: true })}
              />
              {designerState.isImportedFilesVisible && (
                <ImportedFilesDialog
                  dataflowId={dataflowId}
                  datasetId={datasetId}
                  isDialogVisible={designerState.isImportedFilesVisible}
                  onCloseDialog={() => designerDispatch({ type: 'TOGGLE_IMPORTED_FILES_VIEW', payload: false })}
                />
              )}
              <DatasetValidateDialog
                dataflowId={dataflowId}
                dataflowType={designerState.dataflowType}
                dataProviderGroupId={designerState.metaData?.dataflow?.dataProviderGroupId}
                disabled={isDesignDatasetEditorRead || editingStatus?.isEditing || actionsContext.isInProgress}
                icon={
                  actionsContext.isInProgress && actionsContext.validateDatasetProcessing
                    ? 'spinnerAnimate'
                    : 'validate'
                }
                label={
                  actionsContext.isInProgress && actionsContext.validateDatasetProcessing
                    ? resourcesContext.messages['validationInProgress']
                    : resourcesContext.messages['validate']
                }
                onConfirmValidate={onConfirmValidate}
                onConfirmValidateAsProvider={onConfirmValidateAsProvider}
              />
              <Button
                className="p-button-rounded p-button-secondary-transparent p-button-animated-blink"
                icon="warning"
                iconClasses={designerState.datasetStatistics.datasetErrors ? 'warning' : ''}
                label={resourcesContext.messages['showValidations']}
                onClick={() => designerDispatch({ type: 'TOGGLE_VALIDATION_VIEWER_VISIBILITY', payload: true })}
              />

              <Button
                className={`p-button-rounded p-button-secondary-transparent ${
                  !isDesignDatasetEditorRead && (!isDataflowOpen || !designerState.referenceDataset)
                    ? 'p-button-animated-blink'
                    : null
                } datasetSchema-qcRules-help-step`}
                disabled={isDesignDatasetEditorRead || (isDataflowOpen && designerState.referenceDataset)}
                icon="horizontalSliders"
                label={resourcesContext.messages['qcRules']}
                onClick={() => manageDialogs('validationListDialogVisible', true)}
              />

              <Button
                className={`p-button-rounded p-button-secondary-transparent ${
                  !isDesignDatasetEditorRead && (!isDataflowOpen || !designerState.referenceDataset)
                    ? 'p-button-animated-blink'
                    : null
                }`}
                disabled={isDesignDatasetEditorRead || (isDataflowOpen && designerState.referenceDataset)}
                icon="key"
                label={resourcesContext.messages['uniqueConstraints']}
                onClick={() => manageDialogs('isUniqueConstraintsListDialogVisible', true)}
              />

              <Button
                className={`p-button-rounded p-button-secondary-transparent ${
                  !isDesignDatasetEditorRead && !designerState.referenceDataset ? styles.integrationsButton : null
                }`}
                disabled={isDesignDatasetEditorRead || designerState.referenceDataset}
                icon="export"
                iconClasses={styles.integrationsButtonIcon}
                label={resourcesContext.messages['externalIntegrations']}
                onClick={() => manageDialogs('isIntegrationListDialogVisible', true)}
              />
              <DatasetDashboardDialog
                disabled={!designerState.datasetHasData || isDataflowOpen || isDesignDatasetEditorRead}
                levelErrorTypes={designerState.levelErrorTypes}
                tableSchemas={designerState.schemaTables.map(table => table.name)}
              />
              <Button
                className={`p-button-rounded p-button-secondary-transparent datasetSchema-manageCopies-help-step ${
                  !designerState.hasWritePermissions && !isDataflowOpen && !isDesignDatasetEditorRead
                    ? 'p-button-animated-blink'
                    : null
                }`}
                disabled={designerState.hasWritePermissions || isDataflowOpen || isDesignDatasetEditorRead}
                icon="camera"
                label={resourcesContext.messages['snapshots']}
                onClick={() => setIsSnapshotsBarVisible(!isSnapshotsBarVisible)}
              />

              <Button
                className={`p-button-rounded p-button-${
                  designerState.isRefreshHighlighted ? 'primary' : 'secondary-transparent'
                }  ${!isDesignDatasetEditorRead ? 'p-button-animated-blink' : null}`}
                disabled={isDesignDatasetEditorRead}
                icon="refresh"
                label={resourcesContext.messages['refresh']}
                onClick={handleRefresh}
              />
            </div>
          </Toolbar>
        </div>
        {renderSwitchView()}
        {!isNil(designerState.webform) && designerState.viewType['webform'] ? (
          <Webforms
            bigData={designerState.bigData}
            dataflowId={dataflowId}
            datasetId={datasetId}
            isEditor={editingStatus?.isEditing && editingStatus?.editor === userName}
            isIcebergCreated={isIcebergCreated}
            isLoadingIceberg={isLoadingIceberg}
            options={webformOptions}
            state={designerState}
            webform={designerState.webform}
          />
        ) : (
          <TabsDesigner
            bigData={designerState.bigData}
            changeMode={changeMode}
            datasetSchema={designerState.datasetSchema}
            datasetSchemas={designerState.datasetSchemas}
            datasetStatistics={designerState.datasetStatistics}
            designerState={designerState}
            editable={!isDataflowOpen && !isDesignDatasetEditorRead}
            getIsTableCreated={setIsTableCreated}
            getUpdatedTabs={onUpdateTabs}
            isAdmin={isAdmin}
            isCustodian={isCustodian}
            isDataflowCustodian={isDataflowCustodian}
            isDataflowOpen={isDataflowOpen}
            isDesignDatasetEditorRead={isDesignDatasetEditorRead}
            isEditingEnabled={editingStatus?.isEditing}
            isEditor={editingStatus?.isEditing && editingStatus?.editor === userName}
            isGroupedValidationDeleted={dataViewerOptions.isGroupedValidationDeleted}
            isGroupedValidationSelected={dataViewerOptions.isGroupedValidationSelected}
            isIcebergCreated={isIcebergCreated}
            isReferenceDataset={designerState.referenceDataset}
            manageDialogs={manageDialogs}
            manageUniqueConstraint={manageUniqueConstraint}
            onChangeReference={onChangeReference}
            onHideSelectGroupedValidation={onHideSelectGroupedValidation}
            onLoadTableData={onLoadTableData}
            onTabChange={onTabChange}
            onUpdateSchema={onUpdateSchema}
            onUpdateTable={onUpdateTable}
            selectedRuleId={dataViewerOptions.selectedRuleId}
            selectedRuleLevelError={dataViewerOptions.selectedRuleLevelError}
            selectedRuleMessage={dataViewerOptions.selectedRuleMessage}
            selectedShortCode={dataViewerOptions.selectedShortCode}
            selectedTableSchemaId={dataViewerOptions.selectedTableSchemaId}
            setActiveTableSchemaId={tabSchemaId =>
              designerDispatch({
                type: 'SET_DATAVIEWER_OPTIONS',
                payload: { ...dataViewerOptions, tableSchemaId: tabSchemaId }
              })
            }
            setNoEditableCheck={setNoEditableCheck}
            tableImportedMetadata={tableImportedMetadata}
            tableSchemaId={dataViewerOptions.tableSchemaId}
            viewType={designerState.viewType}
          />
        )}

        {designerState.isDatasetsInfoDialogVisible && (
          <Dialog
            footer={renderDialogFooterCloseBtn('isDatasetsInfoDialogVisible')}
            header={`${resourcesContext.messages['datasetsInfo']} - ${resourcesContext.messages['dataflowId']}: ${dataflowId}`}
            onHide={() => {
              manageDialogs('isDatasetsInfoDialogVisible', false);
              resetDatasetInfoFiltersState();
            }}
            visible={designerState.isDatasetsInfoDialogVisible}>
            <DatasetsInfo
              dataflowId={dataflowId}
              dataflowType={designerState.dataflowType}
              datasetId={datasetId}
              isReferenceDataset={isReferenceDataset}
            />
          </Dialog>
        )}

        {designerState.datasetSchema && designerState.tabs && validationContext.isVisible && (
          <Validations
            bigData={designerState.bigData}
            dataflowId={dataflowId}
            dataflowType={designerState.dataflowType}
            dataProviderGroupId={designerState.metaData?.dataflow?.dataProviderGroupId}
            datasetId={datasetId}
            datasetSchema={designerState.datasetSchema}
            datasetSchemas={designerState.datasetSchemas}
            isCitizenScienceDataflow={designerState.isCitizenScienceDataflow}
            tabs={DatasetDesignerUtils.getTabs({
              datasetSchema: designerState.datasetSchema,
              datasetSchemas: designerState.datasetSchemas,
              editable: true
            })}
          />
        )}
        <Snapshots
          isLoadingSnapshotListData={isLoadingSnapshotListData}
          isSnapshotDialogVisible={isSnapshotDialogVisible}
          setIsSnapshotDialogVisible={setIsSnapshotDialogVisible}
          snapshotListData={snapshotListData}
        />
        {validationsListDialog()}
        {renderUniqueConstraintsDialog()}

        <Integrations
          dataflowId={dataflowId}
          datasetId={datasetId}
          designerState={designerState}
          manageDialogs={manageDialogs}
          onUpdateData={onUpdateData}
        />

        <ManageUniqueConstraint
          dataflowId={dataflowId}
          designerState={designerState}
          manageDialogs={manageDialogs}
          refreshList={refreshUniqueList}
          resetUniques={manageUniqueConstraint}
          setConstraintManagingId={setConstraintManagingId}
          setIsUniqueConstraintCreating={setIsUniqueConstraintCreating}
          setIsUniqueConstraintUpdating={setIsUniqueConstraintUpdating}
        />
        {designerState.isConfigureWebformDialogVisible && (
          <Dialog
            footer={renderConfigureWebformFooter}
            header={resourcesContext.messages['configureWebform']}
            onHide={() => {
              designerDispatch({ type: 'RESET_SELECTED_WEBFORM' });
              onCloseConfigureWebformModal();
            }}
            style={{ width: '30%' }}
            visible={designerState.isConfigureWebformDialogVisible}>
            {renderWebformOptionsContent()}
          </Dialog>
        )}

        {designerState.isShowWebformConfigurationDialogVisible && (
          <Dialog
            footer={renderConfigureWebformFooter}
            header={resourcesContext.messages['showWebformConfiguration']}
            onHide={() => {
              onCloseShowWebformConfigurationModal();
            }}
            style={{ width: '30%' }}
            visible={designerState.isShowWebformConfigurationDialogVisible}>
            <p
              dangerouslySetInnerHTML={{
                __html: TextUtils.parseText(resourcesContext.messages['webformName'], {
                  webformName: designerState.webform?.name
                })
              }}></p>
          </Dialog>
        )}

        {designerState.isValidationViewerVisible && (
          <Dialog
            className={styles.paginatorValidationViewer}
            footer={renderValidationsFooter}
            header={resourcesContext.messages['titleValidations']}
            onHide={() => designerDispatch({ type: 'TOGGLE_VALIDATION_VIEWER_VISIBILITY', payload: false })}
            style={{ width: '90%' }}
            visible={designerState.isValidationViewerVisible}>
            <ShowValidationsList
              bigData={designerState.bigData}
              dataflowId={dataflowId}
              datasetId={datasetId}
              datasetName={designerState.datasetSchemaName}
              datasetSchemaId={designerState.datasetSchemaId}
              hasWritePermissions={designerState.hasWritePermissions}
              isWebformView={designerState.viewType.webform}
              levelErrorTypes={designerState.datasetSchema.levelErrorTypes}
              onSelectValidation={onSelectValidation}
              schemaTables={designerState.schemaTables}
              switchToTabularData={switchToTabularData}
              tables={designerState.datasetSchema.tables}
              visible={designerState.isValidationViewerVisible}
            />
          </Dialog>
        )}

        {designerState.isHistoryDialogVisible && (
          <QCGenericHistory
            datasetId={datasetId}
            isDialogVisible={designerState.isHistoryDialogVisible}
            onCloseDialog={onCloseHistoryDialog}
          />
        )}

        <QcSeverityDialog
          datasetId={datasetId}
          datasetSchemaId={designerState.datasetSchemaId}
          defaultSeverity={automaticQCsDefaultLevelError}
          isVisible={isQcSeverityDialogVisible}
          onHide={() => setIsQcSeverityDialogVisible(false)}
          onSaveSuccess={handleSeverityUpdate}
        />

        {designerState.isImportDatasetDialogVisible && (
          <CustomFileUpload
            accept={DatasetUtils.getValidExtensions({ validExtensions: designerState.selectedImportExtension })}
            bigData={designerState.bigData}
            chooseLabel={resourcesContext.messages['selectFile']}
            className={styles.FileUpload}
            dataflowId={dataflowId}
            dataflowName={designerState.dataflowName}
            datasetId={datasetId}
            datasetName={designerState.datasetSchemaName}
            dialogHeader={selectedCustomImportIntegration.name}
            dialogOnHide={() => {
              manageDialogs('isImportDatasetDialogVisible', false);
              setSelectedCustomImportIntegration({ id: null, name: null });
              setUploadingFileName('');
            }}
            dialogVisible={designerState.isImportDatasetDialogVisible}
            infoTooltip={`${
              resourcesContext.messages['supportedFileExtensionsTooltip']
            } ${DatasetUtils.getValidExtensions({
              isTooltip: true,
              validExtensions: designerState.selectedImportExtension
            })}`}
            integrationId={selectedCustomImportIntegration.id ? selectedCustomImportIntegration.id : undefined}
            invalidExtensionMessage={resourcesContext.messages['invalidExtensionFile']}
            isDesignDataset={true}
            isDialog={true}
            maxFileSize={designerState.bigData ? config.MAX_BIG_DATA_FILE_SIZE : config.MAX_CITUS_FILE_SIZE}
            name="file"
            onChangeImportDialogVisibility={onChangeImportDialogVisibility}
            onError={onImportDatasetError}
            onSelect={e => {
              if (e?.files?.[0]?.name) {
                setUploadingFileName(e.files[0].name);
              }
            }}
            onUpload={onUpload}
            replaceCheck={true}
            s3={designerState.bigData ? true : false}
            timeoutBeforeClose={true}
            url={`${window.env.REACT_APP_BACKEND}${
              isNil(selectedCustomImportIntegration.id)
                ? getUrl(DatasetConfig.importFileDatasetUpd, {
                    datasetId: datasetId,
                    dataflowId: dataflowId,
                    delimiter: encodeURIComponent(config.IMPORT_FILE_DELIMITER)
                  })
                : getUrl(DatasetConfig.importFileDatasetExternal, {
                    datasetId: datasetId,
                    integrationId: selectedCustomImportIntegration.id
                  })
            }`}
          />
        )}

        {isImportOtherSystemsDialogVisible && (
          <Dialog
            className={styles.Dialog}
            footer={renderImportOtherSystemsFooter}
            header={selectedCustomImportIntegration.name}
            onHide={() => {
              cleanImportOtherSystemsDialog();
              setSelectedCustomImportIntegration({ id: null, name: null });
            }}
            visible={isImportOtherSystemsDialogVisible}>
            <div
              className={styles.text}
              dangerouslySetInnerHTML={{
                __html: TextUtils.parseText(resourcesContext.messages['importPreviousDataConfirm'], {
                  importName: TextUtils.escapeHtml(selectedCustomImportIntegration.name)
                })
              }}></div>
            <div className={styles.checkboxWrapper}>
              <Checkbox
                checked={designerState.replaceData}
                id="replaceCheckbox"
                inputId="replaceCheckbox"
                onChange={() =>
                  designerDispatch({ type: 'SET_REPLACE_DATA', payload: { value: !designerState.replaceData } })
                }
                role="checkbox"
              />
              <label htmlFor="replaceCheckbox">
                <span
                  className={styles.replaceDataLabel}
                  onClick={() =>
                    designerDispatch({ type: 'SET_REPLACE_DATA', payload: { value: !designerState.replaceData } })
                  }>
                  {resourcesContext.messages['replaceData']}
                </span>
              </label>
            </div>
          </Dialog>
        )}
      </div>
    </SnapshotContext.Provider>
  );
};
