import { Fragment, useContext, useEffect, useState } from 'react';
import PropTypes from 'prop-types';

import isEmpty from 'lodash/isEmpty';
import isNil from 'lodash/isNil';
import isUndefined from 'lodash/isUndefined';
import uniqueId from 'lodash/uniqueId';

import styles from './QuestionAnswerWebformTable.module.scss';

import { IconTooltip } from 'views/_components/IconTooltip';
import { QuestionAnswerWebformRecord } from './_components/QuestionAnswerWebformRecord';
import { Spinner } from 'views/_components/Spinner';

import { DatasetService } from 'services/DatasetService';

import { ResourcesContext } from 'views/_functions/Contexts/ResourcesContext';

import { QuestionAnswerWebformTableUtils } from './_functions/Utils/QuestionAnswerWebformTableUtils';

import { TextUtils } from 'repositories/_utils/TextUtils';

export const QuestionAnswerWebformTable = ({
  bigData,
  dataProviderId,
  dataflowId,
  datasetId,
  errorMessages,
  isEditor,
  isIcebergCreated,
  isLoadingIceberg,
  preparationCode,
  schemaTables,
  tables,
  updatingFieldStore
}) => {
  const { parseData } = QuestionAnswerWebformTableUtils;
  const { parseText } = TextUtils;

  const resourcesContext = useContext(ResourcesContext);

  const [data, setData] = useState([]);
  const [hasErrors, setHasErrors] = useState(false);
  const [isLoading, setIsLoading] = useState(true);
  const [schemaData, setSchemaData] = useState({});

  useEffect(() => {
    onLoadTableData();
  }, [tables]);

  const getFieldSchemaColumnIdByHeader = (records, fieldName) => {
    if (!isEmpty(records)) {
      const filtered = records[0].fields.filter(field => TextUtils.areEquals(field.name, fieldName));

      return !isNil(filtered) && !isEmpty(filtered) ? filtered[0].fieldId : '';
    }
  };

  const getTableErrors = errors => setHasErrors(errors);

  const onLoadTableData = async () => {
    try {
      if (isUndefined(schemaTables?.tableSchemaId)) {
        return;
      }

      const sortFieldSchemaId = !isNil(tables.sortBy)
        ? getFieldSchemaColumnIdByHeader(schemaTables.records, tables.sortBy)
        : undefined;
      let tableData;
      if (bigData) {
        tableData = await DatasetService.getTableDataDL({
          datasetId,
          tableSchemaId: schemaTables?.tableSchemaId,
          pageSize: 100,
          fields: sortFieldSchemaId !== '' && !isUndefined(sortFieldSchemaId) ? `${sortFieldSchemaId}:${1}` : undefined,
          levelError: ['CORRECT', 'INFO', 'WARNING', 'ERROR', 'BLOCKER']
        });
      } else {
        tableData = await DatasetService.getTableData({
          datasetId,
          tableSchemaId: schemaTables?.tableSchemaId,
          pageSize: 100,
          fields: sortFieldSchemaId !== '' && !isUndefined(sortFieldSchemaId) ? `${sortFieldSchemaId}:${1}` : undefined,
          levelError: ['CORRECT', 'INFO', 'WARNING', 'ERROR', 'BLOCKER']
        });
      }

      setData(parseData(tableData.records, tables, schemaTables));
      setSchemaData(tableData);
    } catch (error) {
      console.error('QuestionAnswerWebformTable - onLoadTableData.', error);
    } finally {
      setIsLoading(false);
    }
  };

  const renderErrors = () => {
    const errors = errorMessages(schemaData, tables.name);

    return (
      <ul>
        {errors.map(error => (
          <li key={uniqueId()}>{error}</li>
        ))}
      </ul>
    );
  };

  const renderMissingTables = tableName => (
    <h4
      dangerouslySetInnerHTML={{
        __html: parseText(resourcesContext.messages['tableIsNotCreated'], {
          tableName: TextUtils.escapeHtml(tableName)
        })
      }}
    />
  );

  const renderRecords = () => {
    if (!isEmpty(errorMessages(schemaData, tables.name))) {
      return renderErrors();
    }

    return data.map(record => (
      <Fragment key={uniqueId()}>
        <QuestionAnswerWebformRecord
          bigData={bigData}
          dataflowId={dataflowId}
          dataProviderId={dataProviderId}
          datasetId={datasetId}
          getTableErrors={getTableErrors}
          preparationCode={preparationCode}
          record={record}
          tableSchemaId={schemaTables.tableSchemaId}
          tableSchemaName={tables.name}
          updatingFieldStore={updatingFieldStore}
        />
      </Fragment>
    ));
  };

  return (
    <div className={styles.content}>
      <div
        style={
          bigData && isLoadingIceberg
            ? { opacity: 0.5, pointerEvents: 'none' }
            : isEditor
            ? { opacity: 1 }
            : { opacity: 0.5, pointerEvents: 'none' }
        }>
        {isNil(schemaTables) ? (
          renderMissingTables(tables.name)
        ) : (
          <Fragment>
            <div className={styles.titleWrapper}>
              <h2>{tables.title}</h2>
              {hasErrors && <IconTooltip className={`webform-validationErrors `} levelError={'ERROR'} />}
            </div>

            {isLoading ? <Spinner style={{ top: 0 }} /> : renderRecords()}
          </Fragment>
        )}
      </div>
    </div>
  );
};

QuestionAnswerWebformTable.propTypes = { tables: PropTypes.shape({ name: PropTypes.string, title: PropTypes.string }) };

QuestionAnswerWebformTable.defaultProps = { tables: { name: '', title: '' } };
