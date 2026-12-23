package com.dat.ai_receptionist_web.config;

import com.dat.ai_receptionist_web.context.TenantContext;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;

/**
 * Bọc DataSource để mỗi connection lấy ra cho transaction đều thiết lập
 * {@code set_config('app.tenant_id', ..., true)} (transaction-local) trên PostgreSQL.
 * Việc gán biến phiên được trì hoãn tới ngay trước statement đầu tiên trên connection
 * để Spring/Hibernate có thể gọi {@code setTransactionIsolation} và {@code setReadOnly}
 * trước khi PostgreSQL mở transaction.
 * Khi thiếu TenantContext, reset về rỗng để đảm bảo fail-closed và không rò rỉ từ pool.
 */
@Configuration
public class TenantDataSourceConfig implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof DataSource dataSource && !(bean instanceof TenantAwareDataSource)) {
            return new TenantAwareDataSource(dataSource);
        }
        return bean;
    }

    static final class TenantAwareDataSource extends DelegatingDataSource {
        TenantAwareDataSource(DataSource targetDataSource) {
            super(targetDataSource);
        }

        @Override
        public Connection getConnection() throws SQLException {
            return wrapConnection(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return wrapConnection(super.getConnection(username, password));
        }

        private Connection wrapConnection(Connection connection) {
            UUID tenantId = TenantContext.getTenantIdOrNull();
            UUID preauthUserId = TenantContext.getPreauthUserIdOrNull();
            String preauthTokenHash = TenantContext.getPreauthTokenHashOrNull();
            String preauthNextTokenHash = TenantContext.getPreauthNextTokenHashOrNull();

            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class},
                    new TenantConnectionInvocationHandler(
                            connection,
                            tenantId,
                            preauthUserId,
                            preauthTokenHash,
                            preauthNextTokenHash
                    )
            );
        }

        private static void applyTenantSessionSetting(
                Connection connection,
                UUID tenantId,
                UUID preauthUserId,
                String preauthTokenHash,
                String preauthNextTokenHash
        ) throws SQLException {
            String product = connection.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("postgresql")) {
                return;
            }
            try (PreparedStatement ps = connection.prepareStatement(
                    "SELECT set_config('app.tenant_id', ?, true), " +
                            "set_config('app.preauth_user_id', ?, true), " +
                            "set_config('app.preauth_token_hash', ?, true), " +
                            "set_config('app.preauth_next_token_hash', ?, true)")) {
                ps.setString(1, tenantId != null ? tenantId.toString() : "");
                ps.setString(2, preauthUserId != null ? preauthUserId.toString() : "");
                ps.setString(3, preauthTokenHash != null ? preauthTokenHash : "");
                ps.setString(4, preauthNextTokenHash != null ? preauthNextTokenHash : "");
                ps.execute();
            }
        }

        private static final class TenantConnectionInvocationHandler implements InvocationHandler {
            private static final Set<String> STATEMENT_METHODS = Set.of(
                    "createStatement",
                    "prepareStatement",
                    "prepareCall"
            );

            private final Connection target;
            private final UUID tenantId;
            private final UUID preauthUserId;
            private final String preauthTokenHash;
            private final String preauthNextTokenHash;
            private boolean tenantApplied;

            private TenantConnectionInvocationHandler(
                    Connection target,
                    UUID tenantId,
                    UUID preauthUserId,
                    String preauthTokenHash,
                    String preauthNextTokenHash
            ) {
                this.target = target;
                this.tenantId = tenantId;
                this.preauthUserId = preauthUserId;
                this.preauthTokenHash = preauthTokenHash;
                this.preauthNextTokenHash = preauthNextTokenHash;
            }

            @Override
            public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                String methodName = method.getName();
                if ("equals".equals(methodName)) {
                    return proxy == args[0];
                }
                if ("hashCode".equals(methodName)) {
                    return System.identityHashCode(proxy);
                }
                if ("toString".equals(methodName)) {
                    return "TenantAwareConnection(" + target + ")";
                }
                if (!tenantApplied && STATEMENT_METHODS.contains(methodName)) {
                    applyTenantSessionSetting(
                            target,
                            tenantId,
                            preauthUserId,
                            preauthTokenHash,
                            preauthNextTokenHash
                    );
                    tenantApplied = true;
                }
                try {
                    return method.invoke(target, args);
                } catch (InvocationTargetException ex) {
                    throw ex.getCause();
                }
            }
        }
    }
}
