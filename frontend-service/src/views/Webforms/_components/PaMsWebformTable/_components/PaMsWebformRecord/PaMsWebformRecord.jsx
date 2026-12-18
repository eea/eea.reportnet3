/* eslint-disable react/no-array-index-key */
import { Fragment, useContext, useEffect, useReducer } from 'react';
import PropTypes from 'prop-types';

import isEmpty from 'lodash/isEmpty';
import isNil from 'lodash/isNil';
import uniqBy from 'lodash/uniqBy';
import uniqueId from 'lodash/uniqueId';

import styles from './PaMsWebformRecord.module.scss';

import { Button } from 'views/_components/Button';
import { ConfirmDialog } from 'views/_components/ConfirmDialog';
import { IconTooltip } from 'views/_components/IconTooltip';
import { PaMsWebformField } from './_components/PaMsWebformField';

import { DatasetService } from 'services/DatasetService';

import { NotificationContext } from 'views/_functions/Contexts/NotificationContext';
import { ResourcesContext } from 'views/_functions/Contexts/ResourcesContext';

import { pamsWebformRecordReducer } from './_functions/Reducers/pamsWebformRecordReducer';

import { ErrorUtils, MetadataUtils } from 'views/_functions/Utils';
import { PaMsWebformRecordUtils } from './_functions/Utils/PaMsWebformRecordUtils';
import { WebformsUtils } from 'views/Webforms/_functions/Utils/WebformsUtils';

import { TextUtils } from 'repositories/_utils/TextUtils';

const checkShowRequired = (element, elements) => {
  if (element.required || element.showRequiredCharacter) return true;
  if (element.showRequiredOnCondition) {
    const dependantElement = elements.find(el => el.name === element.showRequiredOnCondition.field);

    // Don't check for specific values
    // We only want the dependant element's value to be not null
    if (element.showRequiredOnCondition.valueNotNull) {
      return (
        (typeof dependantElement.value === 'string' && !!dependantElement.value?.length) ||
        (Array.isArray(dependantElement.value) && !!dependantElement.value?.length) ||
        !!dependantElement.value
      );
    }

    // Check for specific values in dependant element
    if (Array.isArray(element.showRequiredOnCondition.value) && Array.isArray(dependantElement.value)) {
      return element.showRequiredOnCondition.value.some(value => dependantElement.value.includes(value));
    } else if (Array.isArray(element.showRequiredOnCondition.value) && !Array.isArray(dependantElement.value)) {
      return element.showRequiredOnCondition.value.includes(dependantElement.value);
    } else if (!Array.isArray(element.showRequiredOnCondition.value) && Array.isArray(dependantElement.value)) {
      return dependantElement.value.includes(element.showRequiredOnCondition.value);
    } else if (!Array.isArray(element.showRequiredOnCondition.value) && !Array.isArray(dependantElement.value)) {
      return element.showRequiredOnCondition.value === dependantElement.value;
    }
  }
  return false;
};

export const PaMsWebformRecord = ({
  addingOnTableSchemaId,
  bigData,
  calculateSingle,
  columnsSchema,
  dataflowId,
  dataProviderId,
  datasetId,
  datasetSchemaId,
  hasFields,
  isAddingMultiple,
  isFixedNumber = true,
  isGroup,
  isReporting,
  isTableWebform,
  multipleRecords,
  onAddMultipleWebform,
  onFieldUpdate = () => {},
  onRefresh,
  onTabChange,
  onUpdatePamsValue,
  onUpdateSinglesList,
  pamsRecords,
  preparationCode,
  record,
  referencedTableSchemaId,
  selectedTableId,
  tableId,
  tableName,
  tableSchemaName,
  updatingField = { field: null, isUpdating: false },
  webformType
}) => {
  const notificationContext = useContext(NotificationContext);
  const resourcesContext = useContext(ResourcesContext);

  const [pamsWebformRecordState, pamsWebformRecordDispatch] = useReducer(pamsWebformRecordReducer, {
    changedConditionalFieldData: null,
    conditionalFieldChange: false,
    dependantConditionalFieldId: '',
    isConditionalChanged: false,
    isDependantConditionalField: false,
    isDialogVisible: { deleteRow: false, uploadFile: false },
    newRecord: {},
    record,
    selectedMaxSize: '',
    selectedRecordId: null
  });

  const {
    changedConditionalFieldData,
    conditionalFieldChange,
    dependantConditionalFieldId,
    isConditionalChanged,
    isDependantConditionalField,
    isDialogVisible,
    selectedRecordId
  } = pamsWebformRecordState;

  const { parseMultiselect, parseNewRecordData } = PaMsWebformRecordUtils;
  const { parseRecordValidations } = WebformsUtils;

  useEffect(() => {
    pamsWebformRecordDispatch({
      type: 'INITIAL_LOAD',
      payload: { newRecord: parseNewRecordData(record.elements, undefined), record, isDeleting: false }
    });
  }, [record, onTabChange]);

  const onDeleteMultipleWebform = async () => {
    pamsWebformRecordDispatch({ type: 'SET_IS_DELETING', payload: { isDeleting: true } });
    let updateInCascade = pamsWebformRecordState.record?.elements?.some(element => element.deleteInCascade);
    try {
      await DatasetService.deleteRecord({
        datasetId,
        selectedRecordId,
        tableId: selectedTableId ? selectedTableId : tableId,
        updateInCascade
      });
      onRefresh();
      handleDialogs('deleteRow', false);
    } catch (error) {
      if (error.response.status === 423) {
        notificationContext.add({ type: 'GENERIC_BLOCKED_ERROR' }, true);
      } else {
        console.error('PaMsWebformRecord - onDeleteMultipleWebform.', error);
        const {
          dataflow: { name: dataflowName },
          dataset: { name: datasetName }
        } = await MetadataUtils.getMetadata({ dataflowId, datasetId });
        notificationContext.add(
          {
            type: 'DELETE_RECORD_BY_ID_ERROR',
            content: { dataflowId, dataflowName, datasetId, datasetName, customContent: { tableName } }
          },
          true
        );
      }
    }
  };

  const onFillField = (field, option, value, conditional) => {
    pamsWebformRecordDispatch({ type: 'ON_FILL_FIELD', payload: { field, option, value, conditional } });
  };

  const onSaveField = async () => {
    try {
      await DatasetService.createRecord(datasetId, tableId, [parseMultiselect(pamsWebformRecordState.newRecord)]);
    } catch (error) {
      console.error('PaMsWebformRecord - onSaveField.', error);
    }
  };

  // Big data: is this the field whose save is running? (same check as in PaMsWebformField)
  const isElementBeingSaved = element =>
    bigData &&
    updatingField.isUpdating &&
    element.recordId === updatingField.field?.recordId &&
    [element.fieldSchemaId, element.fieldSchema, element.fieldId].includes(
      updatingField.field?.fieldSchemaId ?? updatingField.field?.fieldSchema ?? updatingField.field?.fieldId
    );

  const onToggleFieldVisibility = (dependency, fields = []) => {
    if (!isNil(isGroup) && isGroup()) return true;
    if (isNil(dependency)) return true;
    const filteredDependency = fields
      .filter(field => TextUtils.areEquals(field.name, dependency.field))
      .map(filtered =>
        Array.isArray(filtered?.value) ? filtered?.value : TextUtils.splitByChar(filtered?.value ?? '', ';')
      );

    return filteredDependency
      .flat()
      .map(field => dependency.value.includes(field))
      .includes(true);
  };

  const checkAddButtonVisibility = el => {
    if (isNil(isGroup)) {
      return true;
    } else {
      if (isGroup() && !isNil(el.hasCalculatedFields)) {
        return false;
      } else {
        return true;
      }
    }
  };

  const checkCalculatedFieldVisibility = el => {
    if (isNil(isGroup)) {
      return false;
    } else {
      if (isGroup() && el.calculatedWhenGroup && !el.hideWhenCalculated) {
        return true;
      } else {
        return false;
      }
    }
  };

  const checkCalculatedTableVisibility = el => {
    if (isNil(isGroup)) {
      return false;
    } else {
      if (isGroup() && !isNil(el.hasCalculatedFields)) {
        return true;
      } else {
        return false;
      }
    }
  };

  const checkLabelVisibility = el => {
    if (isNil(isGroup)) {
      return true;
    } else {
      if ((isGroup() && el.hideWhenCalculated) || (!isGroup() && el.hideWhenSingle)) {
        return false;
      } else {
        return true;
      }
    }
  };

  const handleDialogs = (dialog, value) => {
    pamsWebformRecordDispatch({ type: 'HANDLE_DIALOGS', payload: { dialog, value } });
  };

  const renderElements = (elements = [], fieldsBlock = false) => {
    return elements.map((element, i) => {
      const isFieldVisible = element.fieldType === 'EMPTY' && isReporting;
      const isSubTableVisible = element.tableNotCreated && isReporting;
      if (element.type === 'BLOCK') {
        const isBlockWithLabels = element.elements.some(blockElement => blockElement.type === 'LABEL');
        const isSubTable = () => element.elementsRecords.length > 1;

        if (isSubTable()) {
          return (
            <div
              className={isTableWebform && isBlockWithLabels ? styles.tableFieldsBlock : styles.fieldsBlock}
              key={`BLOCK_${i}`}>
              {element.elementsRecords
                .filter(elementsRecord => elementsRecord.recordId === record.recordId)
                .map(record => renderElements(record.elements, isTableWebform && isBlockWithLabels ? true : false))}
            </div>
          );
        }

        return (
          <div
            className={isTableWebform && isBlockWithLabels ? styles.tableFieldsBlock : styles.fieldsBlock}
            key={`BLOCK_${i}`}>
            {element.elementsRecords.map(record =>
              renderElements(record.elements, isTableWebform && isBlockWithLabels ? true : false)
            )}
          </div>
        );
      }

      if (element.type === 'FIELD') {
        const fieldStyle = { width: '100%' };
        if (fieldsBlock) {
          const elementCount = elements.length;
          const elementGap = 5 * elementCount;
          const elementWidth = (100 - elementGap) / elementCount;
          fieldStyle.width = elementWidth;
        }
        return (
          checkLabelVisibility(element) &&
          !isFieldVisible &&
          element.isVisible !== false &&
          onToggleFieldVisibility(element.dependency, elements, element) && (
            <div
              className={isTableWebform && fieldsBlock ? styles.tableField : styles.field}
              key={element.fieldId || element.fieldSchemaId}
              style={fieldStyle}>
              {(element.required || element.title) && isNil(element.customType) && (
                <label className={isTableWebform && fieldsBlock ? styles.fieldLabel : undefined}>
                  {element.title}
                  {<span className={styles.requiredMark}>{checkShowRequired(element, elements) ? ' *' : ''}</span>}
                  {isTableWebform && fieldsBlock && element.tooltip && isNil(element.customType) && (
                    <Button
                      className={`${styles.infoCircle} p-button-rounded p-button-secondary-transparent`}
                      icon="infoCircle"
                      tooltip={element.tooltip}
                      tooltipOptions={{ position: 'top' }}
                    />
                  )}
                </label>
              )}

              {!isTableWebform && element.tooltip && isNil(element.customType) && (
                <Button
                  className={`${styles.infoCircle} p-button-rounded p-button-secondary-transparent`}
                  icon="infoCircle"
                  tooltip={element.tooltip}
                  tooltipOptions={{ position: 'top' }}
                />
              )}
              <div
                className={
                  isElementBeingSaved(element)
                    ? `${styles.fieldWrapper} ${styles.fieldWrapperSaving}`
                    : styles.fieldWrapper
                }>
                <div className={styles.template}>
                  {checkCalculatedFieldVisibility(element) ? (
                    calculateSingle(element)
                  ) : (
                    <PaMsWebformField
                      bigData={bigData}
                      changedConditionalFieldData={changedConditionalFieldData}
                      columnsSchema={columnsSchema}
                      conditionalFieldChange={conditionalFieldChange}
                      dataflowId={dataflowId}
                      dataProviderId={dataProviderId}
                      datasetId={datasetId}
                      datasetSchemaId={datasetSchemaId}
                      dependantConditionalFieldId={dependantConditionalFieldId}
                      element={element}
                      hasErrors={!isNil(element.validations)}
                      isConditional={
                        !isNil(pamsWebformRecordState.record) &&
                        pamsWebformRecordState.record.elements.filter(
                          col =>
                            (!isNil(col.referencedField) &&
                              col.referencedField.masterConditionalFieldId === element.fieldSchemaId) ||
                            (!isEmpty(col?.dependency) && col.dependency.field === element.name)
                        ).length > 0
                      }
                      isConditionalChanged={isConditionalChanged}
                      isDependantConditionalField={isDependantConditionalField}
                      onFieldUpdate={onFieldUpdate}
                      onFillField={onFillField}
                      onSaveField={onSaveField}
                      onUpdatePamsValue={onUpdatePamsValue}
                      onUpdateSinglesList={onUpdateSinglesList}
                      pamsRecords={pamsRecords}
                      preparationCode={preparationCode}
                      record={record}
                      referencedTableSchemaId={referencedTableSchemaId}
                      tableSchemaId={tableId}
                      tableSchemaName={tableSchemaName}
                      updatingField={updatingField}
                    />
                  )}
                </div>
                {element.validations &&
                  uniqBy(element.validations, element => {
                    return [element.message, element.errorLevel].join();
                  }).map(validation => (
                    <IconTooltip
                      className="webform-validationErrors"
                      key={validation.id}
                      levelError={validation.levelError}
                      message={validation.message}
                    />
                  ))}
              </div>
            </div>
          )
        );
      } else if (element.type === 'LABEL') {
        return (
          checkLabelVisibility(element) && (
            <div key={uniqueId(element.title)}>
              {element.level === 2 && <h2 className={styles[`label${element.level}`]}>{element.title}</h2>}
              {element.level === 3 && <h3 className={styles[`label${element.level}`]}>{element.title}</h3>}
              {element.level === 4 && <h3 className={styles[`label${element.level}`]}>{element.title}</h3>}
              {<span style={{ color: 'var(--errors)' }}>{element.showRequiredCharacter ? ' *' : ''}</span>}
              {element.tooltip && isNil(element.customType) && (
                <Button
                  className={`${styles.infoCircle} p-button-rounded p-button-secondary-transparent`}
                  icon="infoCircle"
                  tooltip={element.tooltip}
                  tooltipOptions={{ position: 'top' }}
                />
              )}
            </div>
          )
        );
      } else {
        return (
          !isSubTableVisible &&
          onToggleFieldVisibility(element.dependency, elements, element) && (
            <div
              className={element.showInsideParentTable ? styles.showInsideParentTable : styles.subTable}
              key={element.recordSchemaId}>
              {!element.showInsideParentTable && (
                <div className={styles.title} key={element.recordSchemaId}>
                  <h3>
                    {element.title ? element.title : element.name}
                    {<span style={{ color: 'var(--errors)' }}>{element.showRequiredCharacter ? ' *' : ''}</span>}
                    {element.hasErrors && (
                      <IconTooltip levelError={'ERROR'} message={resourcesContext.messages['tableWithErrorsTooltip']} />
                    )}
                  </h3>

                  {checkAddButtonVisibility(element) && element.multipleRecords && (
                    <Button
                      disabled={
                        (addingOnTableSchemaId === element.tableSchemaId && isAddingMultiple) ||
                        updatingField.isUpdating
                      }
                      icon={
                        addingOnTableSchemaId === element.tableSchemaId && isAddingMultiple ? 'spinnerAnimate' : 'plus'
                      }
                      label={resourcesContext.messages['addRecord']}
                      onClick={() => {
                        let filteredRecordId = null;
                        if (TextUtils.areEquals(element.name, 'OtherObjectives')) {
                          const filteredTable = elements.filter(element =>
                            TextUtils.areEquals(element.name, 'SectorAffected')
                          );

                          if (!isEmpty(filteredTable)) filteredRecordId = filteredTable[0].recordId;
                        }
                        onAddMultipleWebform(element.tableSchemaId, filteredRecordId);
                      }}
                    />
                  )}
                </div>
              )}

              {element.tableNotCreated && (
                <span
                  className={styles.nonExistTable}
                  dangerouslySetInnerHTML={{
                    __html: TextUtils.parseText(resourcesContext.messages['tableIsNotCreated'], {
                      tableName: TextUtils.escapeHtml(element.name)
                    })
                  }}
                />
              )}

              {element.tableSchemaNotEmpty && isEmpty(element.elementsRecords) && (
                <span
                  className={styles.nonExistTable}
                  dangerouslySetInnerHTML={{
                    __html: TextUtils.parseText(resourcesContext.messages['mandatoryTableMessage'], {
                      tableName: TextUtils.escapeHtml(element.name)
                    })
                  }}
                />
              )}

              {checkCalculatedTableVisibility(element)
                ? calculateSingle(element)
                : filterRecords(element, elements).map((record, i) => {
                    return (
                      <PaMsWebformRecord
                        addingOnTableSchemaId={addingOnTableSchemaId}
                        bigData={bigData}
                        calculateSingle={calculateSingle}
                        columnsSchema={columnsSchema}
                        dataflowId={dataflowId}
                        dataProviderId={dataProviderId}
                        datasetId={datasetId}
                        datasetSchemaId={datasetSchemaId}
                        isAddingMultiple={isAddingMultiple}
                        isGroup={isGroup}
                        key={i}
                        multipleRecords={element.multipleRecords}
                        newRecord={pamsWebformRecordState.newRecord}
                        onAddMultipleWebform={onAddMultipleWebform}
                        onFieldUpdate={onFieldUpdate}
                        onRefresh={onRefresh}
                        onTabChange={onTabChange}
                        onUpdatePamsValue={onUpdatePamsValue}
                        onUpdateSinglesList={onUpdateSinglesList}
                        pamsRecords={pamsRecords}
                        preparationCode={preparationCode}
                        record={record}
                        referencedTableSchemaId={element?.tableSchemaId}
                        selectedTableId={element.tableSchemaId}
                        tableId={tableId}
                        tableName={element.title}
                        updatingField={updatingField}
                      />
                    );
                  })}
            </div>
          )
        );
      }
    });
  };

  const filterRecords = (element, elements) => {
    if (!TextUtils.areEquals(element.name, 'OtherObjectives')) {
      return element.elementsRecords;
    }
    const filteredIdField = elements.filter(element => TextUtils.areEquals(element.name, 'Id_SectorObjectives'))[0];
    const filteredIdSchema = element.elements.filter(element =>
      TextUtils.areEquals(element.name, 'Fk_SectorObjectives')
    )[0];

    const filtered = element.elementsRecords.filter(
      record =>
        record.fields.filter(field => field.fieldSchemaId === filteredIdSchema.fieldSchema)[0].value ===
        filteredIdField.value
    );
    return filtered;
  };

  const validationsTemplate = recordData => {
    return (
      <div className={styles.iconTooltipWrapper}>
        {ErrorUtils.getValidationsTemplate(recordData, {
          blockers: resourcesContext.messages['recordBlockers'],
          errors: resourcesContext.messages['recordErrors'],
          warnings: resourcesContext.messages['recordWarnings'],
          infos: resourcesContext.messages['recordInfos']
        })}
      </div>
    );
  };

  const renderWebformContent = content => {
    const errorMessages = renderErrorMessages(content);

    return (
      <div className={styles.content}>
        {multipleRecords && !isEmpty(content.elements) && (
          <div className={styles.actionButtons}>
            {validationsTemplate(parseRecordValidations(pamsWebformRecordState.record))}
            <Button
              className={`${styles.delete} p-button-rounded p-button-secondary p-button-animated-blink`}
              disabled={pamsWebformRecordState.isDeleting || updatingField.isUpdating}
              icon={pamsWebformRecordState.isDeleting ? 'spinnerAnimate' : 'trash'}
              onClick={() => {
                handleDialogs('deleteRow', true);
                pamsWebformRecordDispatch({
                  type: 'GET_DELETE_ROW_ID',
                  payload: { selectedRecordId: content.recordId }
                });
              }}
            />
          </div>
        )}
        {isEmpty(errorMessages) ? (
          renderElements(content.elements)
        ) : (
          <ul className={styles.errorList}>
            {errorMessages.map(msg => (
              <li className={styles.errorItem} key={msg}>
                {msg}
              </li>
            ))}
          </ul>
        )}
      </div>
    );
  };

  const renderErrorMessages = content => {
    switch (webformType) {
      case 'TABLES':
        return renderTableWebformErrorMessages(content);
      case 'PAMS':
        return renderWebformPaMsErrorMessages(content);
      default:
        return [];
    }
  };

  const renderWebformPaMsErrorMessages = content => {
    const errorMessages = [];

    if (isEmpty(record)) {
      errorMessages.push('PLEASE CHOOSE ONE');
    }
    if (hasFields) {
      errorMessages.push(resourcesContext.messages['emptyWebformTable']);
    }
    if (content.totalRecords === 0) {
      errorMessages.push(resourcesContext.messages['webformTableWithLessRecords']);
    }

    return errorMessages;
  };

  const renderTableWebformErrorMessages = content => {
    const errorMessages = [];
    if (hasFields) {
      errorMessages.push(resourcesContext.messages['emptyWebformTable']);
    }
    if (content.totalRecords === 0) {
      errorMessages.push(resourcesContext.messages['webformTableWithLessRecords']);
    }
    if (!multipleRecords && content.totalRecords > 1) {
      errorMessages.push(resourcesContext.messages['webformTableWithMoreRecords']);
    }
    if (!multipleRecords && !isFixedNumber) {
      errorMessages.push(resourcesContext.messages['webformTableWithoutFixedNumber']);
    }

    return errorMessages;
  };

  return (
    <Fragment>
      {renderWebformContent(pamsWebformRecordState.record)}

      {isDialogVisible.deleteRow && (
        <ConfirmDialog
          classNameConfirm={'p-button-danger'}
          disabledConfirm={pamsWebformRecordState.isDeleting}
          header={resourcesContext.messages['deleteRow']}
          iconConfirm={pamsWebformRecordState.isDeleting ? 'spinnerAnimate' : 'check'}
          labelCancel={resourcesContext.messages['no']}
          labelConfirm={resourcesContext.messages['yes']}
          onConfirm={() => onDeleteMultipleWebform(selectedRecordId)}
          onHide={() => handleDialogs('deleteRow', false)}
          visible={isDialogVisible.deleteRow}>
          {resourcesContext.messages['confirmDeleteRow']}
        </ConfirmDialog>
      )}
    </Fragment>
  );
};

PaMsWebformRecord.propTypes = { record: PropTypes.shape({ elements: PropTypes.array }) };

PaMsWebformRecord.defaultProps = { record: { elements: [], totalRecords: 0 } };
