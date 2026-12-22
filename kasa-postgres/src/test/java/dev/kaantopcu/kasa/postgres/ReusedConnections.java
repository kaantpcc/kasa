package dev.kaantopcu.kasa.postgres;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

final class ReusedConnections {

    private ReusedConnections() {
    }

    static DataSource over(DataSource dataSource, int count) throws SQLException {
        BlockingQueue<Connection> free = new LinkedBlockingQueue<>();
        for (int i = 0; i < count; i++) {
            free.add(givenBackOnClose(dataSource.getConnection(), free));
        }
        return proxy(DataSource.class, (target, method, arguments) -> method.getName().equals("getConnection")
                ? free.take()
                : call(dataSource, method, arguments));
    }

    private static Connection givenBackOnClose(Connection connection, BlockingQueue<Connection> free) {
        return proxy(Connection.class, (target, method, arguments) -> method.getName().equals("close")
                ? giveBack((Connection) target, free)
                : call(connection, method, arguments));
    }

    private static Object giveBack(Connection connection, BlockingQueue<Connection> free) {
        free.add(connection);
        return null;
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
