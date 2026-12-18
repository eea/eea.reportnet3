import { Fragment, useContext, useLayoutEffect, useRef, useState } from 'react';

import isEmpty from 'lodash/isEmpty';
import isNil from 'lodash/isNil';

import { config } from 'conf';

import styles from './ManageBusinessDataflow.module.scss';

import { Button } from 'views/_components/Button';
import { CharacterCounter } from 'views/_components/CharacterCounter';
import { Checkbox } from 'views/_components/Checkbox';
import { ConfirmDialog } from 'views/_components/ConfirmDialog';
import { Dialog } from 'views/_components/Dialog';
import { Dropdown } from 'views/_components/Dropdown';
import { ErrorMessage } from 'views/_components/ErrorMessage';
import { InputText } from 'views/_components/InputText';
import { InputTextarea } from 'views/_components/InputTextarea';
import { Spinner } from 'views/_components/Spinner';
import { TooltipButton } from 'views/_components/TooltipButton';

import { BusinessDataflowService } from 'services/BusinessDataflowService';
import { DataflowService } from 'services/DataflowService';
import { RepresentativeService } from 'services/RepresentativeService';
import { UserService } from 'services/UserService';

import { NotificationContext } from 'views/_functions/Contexts/NotificationContext';
import { ResourcesContext } from 'views/_functions/Contexts/ResourcesContext';
import { UserContext } from 'views/_functions/Contexts/UserContext';

import { useInputTextFocus } from 'views/_functions/Hooks/useInputTextFocus';
import { useCheckNotifications } from 'views/_functions/Hooks/useCheckNotifications';

import { TextUtils } from 'repositories/_utils/TextUtils';

export const ManageBusinessDataflow = ({
  dataflowId,
  hasRepresentatives,
  isAdmin,
  isEditing = false,
  isVisible,
  manageDialogs,
  obligation,
  onCreateDataflow,
  onEditDataflow,
  onLoadReportingDataflow,
  onUpdateSoftDelete,
  renderSncData,
  resetObligations,
  state
}) => {
  const dialogName = 'isBusinessDataflowDialogVisible';
  const isDesign = TextUtils.areEquals(state?.status, config.dataflowStatus.DESIGN);

  const notificationContext = useContext(NotificationContext);
  const resourcesContext = useContext(ResourcesContext);
  const userContext = useContext(UserContext);

  const [bigData, setBigData] = useState(false);
  const [deleteInput, setDeleteInput] = useState('');
  const [description, setDescription] = useState(isEditing ? state.description : '');
  const [errors, setErrors] = useState({
    description: { hasErrors: false, message: '' },
    name: { hasErrors: false, message: '' }
  });
  const [fmeUsers, setFmeUsers] = useState([]);
  const [groupOfCompanies, setGroupOfCompanies] = useState([]);
  const [isDeleteDialogVisible, setIsDeleteDialogVisible] = useState(false);
  const [isDeleting, setIsDeleting] = useState(false);
  const [isLoading, setIsLoading] = useState(false);
  const [isSending, setIsSending] = useState(false);
  const [name, setName] = useState(isEditing ? state.name : '');
  const [selectedFmeUser, setSelectedFmeUser] = useState(null);
  const [selectedGroup, setSelectedGroup] = useState(null);
  const [pinDataflow, setPinDataflow] = useState(false);
  const [isPreparationEnabled, setIsPreparationEnabled] = useState(isEditing ? state.preparationEnabled : false);

  const deleteInputRef = useRef(null);
  const inputRef = useRef(null);

  useInputTextFocus(isVisible, inputRef);
  useInputTextFocus(isDeleteDialogVisible, deleteInputRef);

  useLayoutEffect(() => {
    if (isEditing) {
      setSelectedFmeUser({ id: state.fmeUserId, username: state.fmeUserName });
    }
  }, [fmeUsers]);

  useLayoutEffect(() => {
    if (isEditing) {
      setSelectedGroup({ dataProviderGroupId: state.dataProviderGroupId, label: state.dataProviderGroupName });
    }
  }, [groupOfCompanies]);

  const getDropdownsOptions = async () => {
    setIsLoading(true);
    try {
      const responseGroupOfCompanies = await RepresentativeService.getGroupCompanies();
      setGroupOfCompanies(responseGroupOfCompanies.data);

      const responseFmeUsers = await RepresentativeService.getFmeUsers();
      setFmeUsers(responseFmeUsers.data);
    } catch (error) {
      console.error('ManageBusinessDataflow - getDropdownsOptions.', error);
    } finally {
      setIsLoading(false);
    }
  };

  useLayoutEffect(() => {
    if (isEditing) {
      onLoadReportingDataflow();
    }

    if (isAdmin) {
      getDropdownsOptions();
    }
  }, []);

  useCheckNotifications(['DELETE_DATAFLOW_FAILED_EVENT'], setIsDeleting, false);

  const checkErrors = () => {
    let hasErrors = false;

    if (isEmpty(name.trim())) {
      handleErrors({
        field: 'name',
        hasErrors: true,
        message: resourcesContext.messages['emptyNameValidationError']
      });
      hasErrors = true;
    }

    if (isEmpty(description.trim())) {
      handleErrors({
        field: 'description',
        hasErrors: true,
        message: resourcesContext.messages['emptyDescriptionValidationError']
      });
      hasErrors = true;
    }

    if (description.length > config.INPUT_MAX_LENGTH) {
      handleErrors({
        field: 'description',
        hasErrors: true,
        message: `${resourcesContext.messages['dataflowDescriptionValidationMax']} (${resourcesContext.messages['maxAllowedCharacters']} ${config.INPUT_MAX_LENGTH})`
      });
      hasErrors = true;
    }

    if (name.length > config.INPUT_MAX_LENGTH) {
      handleErrors({
        field: 'name',
        hasErrors: true,
        message: `${resourcesContext.messages['dataflowNameValidationMax']} (${resourcesContext.messages['maxAllowedCharacters']} ${config.INPUT_MAX_LENGTH})`
      });
      hasErrors = true;
    }

    return hasErrors;
  };

  const handleErrors = ({ field, hasErrors, message }) => {
    setErrors(prevState => ({ ...prevState, [field]: { message, hasErrors } }));
  };

  const onSelectGroup = group => setSelectedGroup(group);
  const onSelectFmeUser = fmeUser => setSelectedFmeUser(fmeUser);

  const onHideDataflowDialog = () => {
    resetObligations();
    manageDialogs(dialogName, false);
  };

  const afterSoft = (deleted, dialog) => {
    manageDialogs(dialog, false);
    onUpdateSoftDelete(deleted);
    onHideDataflowDialog();
  };

  const handleDeleteError = error => {
    if (error.response.status === 423) {
      notificationContext.add({ type: 'GENERIC_BLOCKED_ERROR' }, true);
    } else {
      console.error('ManageBusinessDataflow - onDeleteDataflow.', error);
      notificationContext.add({ type: 'DATAFLOW_DELETE_BY_ID_ERROR', content: { dataflowId } }, true);
    }
    setIsDeleting(false);
  };

  const onDeleteDataflow = async () => {
    setIsDeleting(true);
    try {
      await DataflowService.delete(dataflowId);
    } catch (error) {
      handleDeleteError(error);
    } finally {
      userContext.setCurrentDataflowType(undefined);
    }
  };

  const onSoftDeleteDataflow = async () => {
    if (state.deleted) return;
    setIsDeleting(true);
    try {
      await DataflowService.softDelete(dataflowId);
      onLoadReportingDataflow();
    } catch (error) {
      handleDeleteError(error);
    } finally {
      afterSoft(true, 'isSoftDeleteDialogVisible');
    }
  };

  const onReverseSoftDelete = async () => {
    if (!state.deleted) return;
    setIsDeleting(true);
    try {
      await DataflowService.reverseSoftDelete(dataflowId);
    } catch (error) {
      handleDeleteError(error);
    } finally {
      afterSoft(false, 'isReverseSoftDeleteDialogVisible');
    }
  };

  const onManageBusinessDataflow = async () => {
    if (checkErrors()) return;

    try {
      setIsSending(true);
      if (isEditing) {
        await BusinessDataflowService.update(
          dataflowId,
          description,
          obligation.id,
          name,
          selectedGroup.dataProviderGroupId,
          selectedFmeUser.id,
          bigData,
          isPreparationEnabled
        );
        manageDialogs(dialogName, false);
        onEditDataflow(name, description);
      } else {
        const { data } = await BusinessDataflowService.create(
          name,
          description,
          obligation.id,
          selectedGroup.dataProviderGroupId,
          selectedFmeUser.id,
          bigData,
          true,
          isPreparationEnabled
        );
        if (pinDataflow) {
          const inmUserProperties = { ...userContext.userProps };
          inmUserProperties.pinnedDataflows.push(data.toString());

          await UserService.updateConfiguration(inmUserProperties);
          userContext.onChangePinnedDataflows(inmUserProperties.pinnedDataflows);
        }
        onCreateDataflow('isBusinessDataflowDialogVisible');
      }
    } catch (error) {
      if (TextUtils.areEquals(error?.response?.data, 'Dataflow name already exists')) {
        handleErrors({ field: 'name', hasErrors: true, message: resourcesContext.messages['dataflowNameExists'] });
        notificationContext.add({ type: 'DATAFLOW_NAME_EXISTS' }, true);
      } else {
        console.error('ManageBusinessDataflow - onManageBusinessDataflow.', error);
        const notification = isEditing
          ? { type: 'BUSINESS_DATAFLOW_UPDATING_ERROR', content: { dataflowId, dataflowName: name } }
          : { type: 'BUSINESS_DATAFLOW_CREATION_ERROR', content: { dataflowName: name } };

        notificationContext.add(notification, true);
      }
    } finally {
      setIsSending(false);
    }
  };

  const renderPreparationEnabled = () => {
    return (
      <div className={styles.checkboxWrapper}>
        <Checkbox
          ariaLabel={resourcesContext.messages['preparationEnabled']}
          checked={isPreparationEnabled}
          id="preparationEnabledCheckbox"
          inputId="preparationEnabledCheckbox"
          onChange={() => setIsPreparationEnabled(!isPreparationEnabled)}
          role="checkbox"
        />
        <label>
          <span onClick={() => setIsPreparationEnabled(!isPreparationEnabled)}>
            {resourcesContext.messages['preparationEnabled']}
          </span>
        </label>
        <TooltipButton
          message={resourcesContext.messages['preparationEnabledMessage']}
          uniqueIdentifier="PreparationEnabled"></TooltipButton>
      </div>
    );
  };

  const renderDialogFooter = () => {
    const renderDeleteDataflowButton = () => {
      if (isEditing && isDesign && isAdmin) {
        return (
          <Button
            className="p-button-danger p-button-animated-blink"
            icon="trash"
            label={resourcesContext.messages['deleteDataflowButton']}
            onClick={() => setIsDeleteDialogVisible(true)}
          />
        );
      }
    };

    const renderCheckBoxPinned = () => {
      if (!isEditing) {
        return (
          <div className={styles.checkboxWrapper}>
            <Checkbox
              ariaLabel={resourcesContext.messages['pinDataflow']}
              checked={pinDataflow}
              id="replaceCheckbox"
              inputId="replaceCheckbox"
              onChange={() => setPinDataflow(!pinDataflow)}
              role="checkbox"
            />
            <label>
              <span onClick={() => setPinDataflow(!pinDataflow)}>{resourcesContext.messages['pinDataflow']}</span>
            </label>
            <TooltipButton
              message={resourcesContext.messages['pinDataflowMessage']}
              uniqueIdentifier="pinDataflow"></TooltipButton>
          </div>
        );
      }
    };

    const renderBigDataStorage = () => {
      if (!isEditing) {
        return (
          <div className={styles.checkboxWrapper}>
            <Checkbox
              ariaLabel={resourcesContext.messages['bigDataStorage']}
              checked={bigData}
              id="bigDataCheckbox"
              inputId="bigDataCheckbox"
              onChange={() => setBigData(!bigData)}
              role="checkbox"
            />
            <label>
              <span onClick={() => setBigData(!bigData)}>{resourcesContext.messages['bigDataStorage']}</span>
            </label>
            <TooltipButton
              message={resourcesContext.messages['bigDataStorageMessage']}
              uniqueIdentifier="bigDataStorage"></TooltipButton>
          </div>
        );
      }
    };

    return (
      <Fragment>
        <div className="p-toolbar-group-left">
          {renderDeleteDataflowButton()}
          {state && !state.deleted && (
            <Button
              className="p-button-danger p-button-animated-blink"
              icon="trash"
              label={resourcesContext.messages['softDeleteDataflowButton']}
              onClick={() => manageDialogs('isSoftDeleteDialogVisible', true)}
            />
          )}
          {state && state.deleted && (
            <Button
              className="p-button-danger p-button-animated-blink"
              icon="trash"
              label={resourcesContext.messages['reverseSoftDeleteDataflowButton']}
              onClick={() => manageDialogs('isReverseSoftDeleteDialogVisible', true)}
            />
          )}
          {renderCheckBoxPinned()}
        </div>
        <div className={styles.dialogFooter}>
          <div className="p-toolbar-group-left">{renderBigDataStorage()}</div>
          {bigData && (
            <div className={`p-toolbar-group-left ${styles.checkboxWrapper}`}>
              <div className={styles.checkboxItem}>{renderSncData && renderSncData(false, true, true)}</div>
              <div className={styles.checkboxItem}>{renderPreparationEnabled()}</div>
            </div>
          )}
        </div>
        <Button
          className={`p-button-primary ${
            !isEmpty(name) &&
            !isEmpty(description) &&
            !isNil(obligation.id) &&
            !isNil(selectedFmeUser?.id) &&
            !isNil(selectedGroup?.dataProviderGroupId) &&
            !isSending
              ? 'p-button-animated-blink'
              : ''
          }`}
          disabled={
            isEmpty(name) ||
            isEmpty(description) ||
            isNil(obligation.id) ||
            isNil(selectedFmeUser?.id) ||
            isNil(selectedGroup?.dataProviderGroupId) ||
            isSending
          }
          icon={isSending ? 'spinnerAnimate' : isEditing ? 'check' : 'plus'}
          label={isEditing ? resourcesContext.messages['save'] : resourcesContext.messages['create']}
          onClick={() => (isSending ? {} : onManageBusinessDataflow())}
        />
        <Button
          className={`p-button-secondary button-right-aligned p-button-animated-blink ${styles.cancelButton}`}
          icon="cancel"
          label={isEditing ? resourcesContext.messages['cancel'] : resourcesContext.messages['close']}
          onClick={onHideDataflowDialog}
        />
      </Fragment>
    );
  };

  const renderForm = () => {
    if (isLoading) {
      return <Spinner className={styles.spinnerCenter} />;
    }

    return (
      <Fragment>
        <div className={`formField ${errors.name.hasErrors ? 'error' : ''}`}>
          <InputText
            hasMaxCharCounter={true}
            id="dataflowName"
            maxLength={config.INPUT_MAX_LENGTH}
            onBlur={checkErrors}
            onChange={event => setName(event.target.value)}
            onFocus={() => handleErrors({ field: 'name', hasErrors: false, message: '' })}
            placeholder={resourcesContext.messages['createDataflowName']}
            ref={inputRef}
            value={name}
          />
          {!isEmpty(errors.name.message) && <ErrorMessage message={errors.name.message} />}
        </div>

        <div className={`formField ${errors.description.hasErrors ? 'error' : ''}`}>
          <InputTextarea
            className={styles.inputTextArea}
            disabled={isEditing && !isDesign}
            id="dataflowDescription"
            onBlur={checkErrors}
            onChange={event => setDescription(event.target.value)}
            onFocus={() => handleErrors({ field: 'description', hasErrors: false, message: '' })}
            placeholder={resourcesContext.messages['createDataflowDescription']}
            rows={10}
            value={description}
          />
          <div className={styles.errorAndCounterWrapper}>
            <CharacterCounter
              currentLength={description.length}
              maxLength={config.INPUT_MAX_LENGTH}
              style={{ marginTop: '0.25rem' }}
            />
            {!isEmpty(errors.description.message) && <ErrorMessage message={errors.description.message} />}
          </div>
        </div>
        <div className={styles.dropdownsWrapper}>
          <Dropdown
            appendTo={document.body}
            ariaLabel="groupOfCompanies"
            className={styles.groupOfCompaniesWrapper}
            disabled={isEditing && (!isAdmin || !isDesign || hasRepresentatives)}
            name="groupOfCompanies"
            onChange={event => onSelectGroup(event.target.value)}
            onFocus={() => handleErrors({ field: 'groupOfCompanies', hasErrors: false, message: '' })}
            optionLabel="label"
            options={!isAdmin ? (!isNil(selectedGroup) ? [selectedGroup] : []) : groupOfCompanies}
            placeholder={resourcesContext.messages['selectGroupOfCompanies']}
            tooltip={
              isAdmin && isDesign && hasRepresentatives
                ? resourcesContext.messages['providerGroupsDisabledTooltip']
                : ''
            }
            value={selectedGroup}
          />

          <Dropdown
            appendTo={document.body}
            ariaLabel="fmeUsers"
            className={styles.fmeUsersWrapper}
            disabled={isEditing && (!isAdmin || !isDesign)}
            name="fmeUsers"
            onChange={event => onSelectFmeUser(event.target.value)}
            onFocus={() => handleErrors({ field: 'fmeUsers', hasErrors: false, message: '' })}
            optionLabel="username"
            options={!isAdmin ? (!isNil(selectedFmeUser) ? [selectedFmeUser] : []) : fmeUsers}
            placeholder={resourcesContext.messages['selectFmeUser']}
            value={selectedFmeUser}
          />
        </div>
        <div className={`${styles.search}`}>
          <Button
            disabled={isEditing && !isDesign}
            icon="search"
            label={resourcesContext.messages['searchObligations']}
            onClick={() => manageDialogs('isReportingObligationsDialogVisible', true)}
          />
          <InputText
            className={`${styles.searchInput} ${errors?.obligation?.hasErrors ? styles.searchErrors : ''}`}
            id="obligation"
            placeholder={resourcesContext.messages['associatedObligation']}
            readOnly={true}
            type="text"
            value={obligation.title}
          />
          <label className="srOnly" htmlFor="obligation">
            {resourcesContext.messages['searchObligations']}
          </label>
        </div>
      </Fragment>
    );
  };

  return (
    <Fragment>
      <Dialog
        className="responsiveDialog"
        footer={renderDialogFooter()}
        header={
          isEditing
            ? resourcesContext.messages['editBusinessDataflowDialogHeader']
            : resourcesContext.messages['createBusinessDataflowDialogHeader']
        }
        onHide={onHideDataflowDialog}
        visible={isVisible}>
        <div className={styles.dialogContent}>{renderForm()}</div>
        {isEditing && <div className={styles.preparationWrapper}>{renderPreparationEnabled()}</div>}
      </Dialog>

      {isDeleteDialogVisible && (
        <ConfirmDialog
          classNameConfirm={'p-button-danger'}
          disabledConfirm={!TextUtils.areEquals(deleteInput, state.name) || isDeleting}
          header={resourcesContext.messages['deleteBusinessDataflowDialogHeader']}
          iconConfirm={isDeleting && 'spinnerAnimate'}
          labelCancel={resourcesContext.messages['no']}
          labelConfirm={resourcesContext.messages['yes']}
          onConfirm={onDeleteDataflow}
          onHide={() => setIsDeleteDialogVisible(false)}
          visible={isDeleteDialogVisible}>
          <p>{resourcesContext.messages['deleteDataflow']}</p>
          <p
            dangerouslySetInnerHTML={{
              __html: TextUtils.parseText(resourcesContext.messages['deleteDataflowConfirm'], {
                dataflowName: TextUtils.escapeHtml(state.name)
              })
            }}></p>
          <InputText
            className={`${styles.inputText}`}
            id="deleteDataflow"
            maxLength={config.INPUT_MAX_LENGTH}
            name={resourcesContext.messages['deleteDataflowButton']}
            onChange={event => setDeleteInput(event.target.value)}
            ref={deleteInputRef}
            value={deleteInput}
          />
        </ConfirmDialog>
      )}

      {state?.isSoftDeleteDialogVisible && (
        <ConfirmDialog
          classNameConfirm={'p-button-danger'}
          disabledConfirm={!TextUtils.areEquals(deleteInput, state.name) || isDeleting}
          header={resourcesContext.messages['delete'].toUpperCase()}
          iconConfirm={isDeleting && 'spinnerAnimate'}
          labelCancel={resourcesContext.messages['no']}
          labelConfirm={resourcesContext.messages['yes']}
          onConfirm={onSoftDeleteDataflow}
          onHide={() => manageDialogs('isSoftDeleteDialogVisible', false)}
          visible={state.isSoftDeleteDialogVisible}>
          <p>{resourcesContext.messages['softDeleteDataflow']}</p>
          <p
            dangerouslySetInnerHTML={{
              __html: TextUtils.parseText(resourcesContext.messages['markDeletedDataflowConfirm'], {
                dataflowName: TextUtils.escapeHtml(state.name)
              })
            }}></p>
          <InputText
            autoFocus={true}
            className={styles.inputText}
            id={'softDeleteDataflow'}
            maxLength={config.INPUT_MAX_LENGTH}
            name={resourcesContext.messages['softDeleteDataflowButton']}
            onChange={event => setDeleteInput(event.target.value)}
            ref={deleteInputRef}
            value={deleteInput}
          />
        </ConfirmDialog>
      )}
      {state?.isReverseSoftDeleteDialogVisible && (
        <ConfirmDialog
          classNameConfirm={'p-button-danger'}
          disabledConfirm={!TextUtils.areEquals(deleteInput, state.name) || isDeleting}
          header={resourcesContext.messages['restore'].toUpperCase()}
          iconConfirm={isDeleting && 'spinnerAnimate'}
          labelCancel={resourcesContext.messages['no']}
          labelConfirm={resourcesContext.messages['yes']}
          onConfirm={onReverseSoftDelete}
          onHide={() => manageDialogs('isReverseSoftDeleteDialogVisible', false)}
          visible={state.isReverseSoftDeleteDialogVisible}>
          <p>{resourcesContext.messages['reverseSoftDeleteDataflow']}</p>
          <p
            dangerouslySetInnerHTML={{
              __html: TextUtils.parseText(resourcesContext.messages['markDeletedDataflowConfirm'], {
                dataflowName: TextUtils.escapeHtml(state.name)
              })
            }}></p>
          <InputText
            autoFocus={true}
            className={styles.inputText}
            id={'reverseSoftDeleteDataflow'}
            maxLength={config.INPUT_MAX_LENGTH}
            name={resourcesContext.messages['reverseSoftDeleteDataflowConfirm']}
            onChange={event => setDeleteInput(event.target.value)}
            ref={deleteInputRef}
            value={deleteInput}
          />
        </ConfirmDialog>
      )}
    </Fragment>
  );
};
