package com.dat.ai_receptionist_web.config;

import com.dat.ai_receptionist_web.context.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TenantDataSourceConfigTest {
    private static final UUID TENANT_ID = UUID.fromString("00000000-0000-4000-8000-000000000001");

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    void defersTenantSetConfigUntilAfterIsolationAndReadOnlyAreConfigured() throws SQLException {
        TenantContext.setTenantId(TENANT_ID);

        DataSource targetDataSource = mock(DataSource.class);
        Connection rawConnection = mock(Connection.class);
        DatabaseMetaData metaData = mock(DatabaseMetaData.class);
        PreparedStatement setConfigPs = mock(PreparedStatement.class);
        PreparedStatement businessPs = mock(PreparedStatement.class);

        when(targetDataSource.getConnection()).thenReturn(rawConnection);
        when(rawConnection.getMetaData()).thenReturn(metaData);
        when(metaData.getDatabaseProductName()).thenReturn("PostgreSQL");
        when(rawConnection.prepareStatement(anyString()))
                .thenReturn(setConfigPs)
                .thenReturn(businessPs);

        DataSource wrapped = (DataSource) new TenantDataSourceConfig()
                .postProcessAfterInitialization(targetDataSource, "dataSource");

        Connection conn = wrapped.getConnection();
        // Neither metadata nor set_config should run before transaction isolation is set.
        verify(rawConnection, never()).prepareStatement(anyString());

        conn.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        conn.setReadOnly(true);
        verify(rawConnection, never()).prepareStatement(anyString());

        conn.prepareStatement("SELECT 1");
        conn.prepareStatement("SELECT 2");

        InOrder order = inOrder(rawConnection, setConfigPs);
        order.verify(rawConnection).setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        order.verify(rawConnection).setReadOnly(true);
        order.verify(rawConnection).prepareStatement(org.mockito.ArgumentMatchers.contains("set_config('app.tenant_id'"));
        order.verify(setConfigPs).setString(1, TENANT_ID.toString());
        order.verify(setConfigPs).execute();
        order.verify(setConfigPs).close();
        order.verify(rawConnection).prepareStatement("SELECT 1");
        order.verify(rawConnection).prepareStatement("SELECT 2");
        verify(rawConnection, times(3)).prepareStatement(anyString());
    }
}
