package dev.kaantopcu.kasa.postgres;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;

final class OneConnectionDataSource {

    private OneConnectionDataSource() {
    }

    static DataSource over(DataSource dataSource) throws SQLException {
        Connection shared = dataSource.getConnection();
        Connection neverClosed = proxy(Connection.class,
                (target, method, arguments) -> method.getName().equals("close") ? null : call(shared, method, arguments));
        return proxy(DataSource.class,
                (target, method, arguments) -> method.getName().equals("getConnection")
                        ? neverClosed
                        : call(dataSource, method, arguments));
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }

    private static Object call(Object target, Method method, Object[] arguments) throws Throwable {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
