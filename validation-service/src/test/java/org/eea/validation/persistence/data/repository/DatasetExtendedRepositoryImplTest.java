package org.eea.validation.persistence.data.repository;

import org.eea.validation.exception.EEAInvalidSQLException;
import org.hibernate.Cache;
import org.hibernate.HibernateException;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.jdbc.ReturningWork;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;

import javax.persistence.EntityManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * The Class DatasetExtendedRepositoryImplTest.
 */
@RunWith(MockitoJUnitRunner.class)
public class DatasetExtendedRepositoryImplTest {
    
    /**
     * The dataset extended repository.
     */
    @InjectMocks
    private DatasetExtendedRepositoryImpl datasetExtendedRepository;
    
    /**
     * The entity manager.
     */
    @Mock
    private EntityManager entityManager;
    
    /**
     * The session.
     */
    @Mock
    private Session session;
    
    /**
     * The connection.
     */
    @Mock
    private Connection connection;
    
    /**
     * The statement.
     */
    @Mock
    private PreparedStatement statement;
    
    /**
     * The result set.
     */
    @Mock
    private ResultSet resultSet;
    
    /**
     * Inits the mocks: the session runs the work on the mocked connection.
     *
     * @throws Exception the exception
     */
    @Before
    public void initMocks() throws Exception {
        when(entityManager.getDelegate()).thenReturn(session);
        when(session.doReturningWork(any())).thenAnswer(
                invocation -> ((ReturningWork<?>) invocation.getArgument(0)).execute(connection));
        when(connection.prepareStatement(any())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
    }
    
    /**
     * The query check runs on a read-only connection, set before the SQL is prepared.
     *
     * @throws Exception the exception
     */
    @Test
    public void validateQueryUsesReadOnlyConnectionTest() throws Exception {
        when(connection.isReadOnly()).thenReturn(false);
        
        datasetExtendedRepository.validateQuery("explain select 1", 1L);
        
        InOrder order = inOrder(connection, statement);
        order.verify(connection).setReadOnly(true);
        order.verify(connection).setSchema("dataset_1");
        order.verify(connection).prepareStatement("explain select 1");
        order.verify(statement).executeQuery();
    }
    
    /**
     * A connection that is already read-only is used as it is. Saving a rule checks its SQL twice in
     * one transaction (test, then cost): the second check must not try to change the read-only
     * property in the middle of that transaction, which the database driver refuses.
     *
     * @throws Exception the exception
     */
    @Test
    public void validateQueryKeepsReadOnlyConnectionTest() throws Exception {
        when(connection.isReadOnly()).thenReturn(true);
        
        datasetExtendedRepository.validateQuery("explain select 1", 1L);
        
        verify(connection, never()).setReadOnly(anyBoolean());
        InOrder order = inOrder(connection, statement);
        order.verify(connection).setSchema("dataset_1");
        order.verify(connection).prepareStatement("explain select 1");
        order.verify(statement).executeQuery();
    }
    
    /**
     * A statement the database refuses during the check ends as an invalid SQL error carrying the
     * database message, the way Hibernate reports a failure inside the work.
     *
     * @throws Exception the exception
     */
    @Test
    public void validateQueryRefusedStatementTest() throws Exception {
        rethrowSqlExceptionsAsHibernateException();
        when(connection.isReadOnly()).thenReturn(false);
        doThrow(new SQLException("ERROR: syntax error at or near \"ANALYZE\""))
                .when(statement).executeQuery();
        
        try {
            datasetExtendedRepository.validateQuery("explain select * from (ANALYZE SELECT 1\n) as q", 1L);
            fail("EEAInvalidSQLException expected");
        } catch (EEAInvalidSQLException e) {
            assertEquals("ERROR: syntax error at or near \"ANALYZE\"", e.getMessage());
        }
        verify(connection).setReadOnly(true);
    }
    
    /**
     * The cost estimate runs on a read-only connection, set before the SQL is prepared (VG-025): the
     * database refuses nextval() and any other change, also in functions run while planning.
     *
     * @throws Exception the exception
     */
    @Test
    public void evaluateSqlRuleUsesReadOnlyConnectionTest() throws Exception {
        Cache cache = mockSecondLevelCache();
        when(connection.isReadOnly()).thenReturn(false);
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getString(1)).thenReturn("[{\"Plan\":{\"Total Cost\":1.5}}]");
        
        assertEquals("[{\"Plan\":{\"Total Cost\":1.5}}]",
                datasetExtendedRepository.evaluateSqlRule(1L, "EXPLAIN (FORMAT JSON) select 1"));
        
        InOrder order = inOrder(connection, statement);
        order.verify(connection).setReadOnly(true);
        order.verify(connection).setSchema("dataset_1");
        order.verify(connection).prepareStatement("EXPLAIN (FORMAT JSON) select 1");
        order.verify(statement).executeQuery();
        verify(session).setDefaultReadOnly(true);
        verify(cache).evictAllRegions();
    }
    
    /**
     * A connection that is already read-only is used as it is: inside a running transaction the
     * read-only property cannot be changed any more, and it does not need to be.
     *
     * @throws Exception the exception
     */
    @Test
    public void evaluateSqlRuleKeepsReadOnlyConnectionTest() throws Exception {
        Cache cache = mockSecondLevelCache();
        when(connection.isReadOnly()).thenReturn(true);
        when(resultSet.next()).thenReturn(false);
        
        assertEquals("", datasetExtendedRepository.evaluateSqlRule(1L, "EXPLAIN (FORMAT JSON) select 1"));
        
        verify(connection, never()).setReadOnly(anyBoolean());
        verify(connection).setSchema("dataset_1");
        verify(statement).executeQuery();
        verify(cache).evictAllRegions();
    }
    
    /**
     * A statement the database refuses, such as nextval() on the read-only connection, ends as an
     * invalid SQL error, the way Hibernate reports a failure inside the work.
     *
     * @throws Exception the exception
     */
    @Test
    public void evaluateSqlRuleRefusedStatementTest() throws Exception {
        rethrowSqlExceptionsAsHibernateException();
        when(connection.isReadOnly()).thenReturn(false);
        doThrow(new SQLException("ERROR: cannot execute nextval() in a read-only transaction"))
                .when(statement).executeQuery();
        String sql = "EXPLAIN (FORMAT JSON) select nextval('s')";
        
        try {
            datasetExtendedRepository.evaluateSqlRule(1L, sql);
            fail("EEAInvalidSQLException expected");
        } catch (EEAInvalidSQLException e) {
            assertEquals("SQL not valid: " + sql, e.getMessage());
        }
        verify(connection).setReadOnly(true);
        // the entity manager gave the session for the work and was not used again
        verify(entityManager).getDelegate();
        verifyNoMoreInteractions(entityManager);
    }
    
    /**
     * Mocks the second level cache that evaluateSqlRule clears after the estimate.
     *
     * @return the cache
     */
    private Cache mockSecondLevelCache() {
        SessionFactory sessionFactory = mock(SessionFactory.class);
        Cache cache = mock(Cache.class);
        when(entityManager.unwrap(Session.class)).thenReturn(session);
        when(session.getSessionFactory()).thenReturn(sessionFactory);
        when(sessionFactory.getCache()).thenReturn(cache);
        return cache;
    }
    
    /**
     * Makes the session report an SQLException thrown inside the work as Hibernate does: wrapped in
     * a HibernateException.
     */
    private void rethrowSqlExceptionsAsHibernateException() {
        doAnswer(invocation -> {
            try {
                return ((ReturningWork<?>) invocation.getArgument(0)).execute(connection);
            } catch (SQLException e) {
                throw new HibernateException("error executing work", e);
            }
        }).when(session).doReturningWork(any());
    }
}
