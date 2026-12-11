package com.dwinovo.numen.api.db;

import com.dwinovo.numen.api.store.StoreException;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * 一条连接上的一次工作,既能读也能写({@link Tx})。只读的调用方拿到的是 {@link #reading()}:一个只带查询的视图,
 * 转型也摸不到写。只在写车道上用。
 */
final class Session implements Tx {

    private final Connection connection;
    private final List<Runnable> afterCommit = new ArrayList<>();
    private final Reads reading = new Reads() {
        @Override
        public <T> List<T> query(String sql, Function<Rows, T> mapper, Object... params) {
            return Session.this.query(sql, mapper, params);
        }

        @Override
        public <T> Optional<T> queryOne(String sql, Function<Rows, T> mapper, Object... params) {
            return Session.this.queryOne(sql, mapper, params);
        }
    };

    Session(Connection connection) {
        this.connection = connection;
    }

    Reads reading() {
        return reading;
    }

    List<Runnable> afterCommitCallbacks() {
        return afterCommit;
    }

    @Override
    public int update(String sql, Object... params) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            return statement.executeUpdate();
        } catch (SQLException e) {
            throw new StoreException("SQL failed: " + sql, e);
        }
    }

    @Override
    public void dropColumn(String table, String column) {
        if (hasColumn(table, column)) {
            update("ALTER TABLE " + table + " DROP COLUMN " + column);
        }
    }

    /** 这张表此刻有没有这一列。名字不分大小写地比:没加引号的标识,各家数据库存成的大小写不一样。 */
    private boolean hasColumn(String table, String column) {
        try (ResultSet columns = connection.getMetaData().getColumns(connection.getCatalog(), connection.getSchema(), null, null)) {
            while (columns.next()) {
                if (table.equalsIgnoreCase(columns.getString("TABLE_NAME"))
                        && column.equalsIgnoreCase(columns.getString("COLUMN_NAME"))) {
                    return true;
                }
            }
            return false;
        } catch (SQLException e) {
            throw new StoreException("Could not read the columns of " + table, e);
        }
    }

    @Override
    public <T> List<T> query(String sql, Function<Rows, T> mapper, Object... params) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bind(statement, params);
            try (ResultSet rs = statement.executeQuery()) {
                Rows row = new RowView(rs);
                List<T> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(mapper.apply(row));
                }
                return out;
            }
        } catch (SQLException e) {
            throw new StoreException("SQL failed: " + sql, e);
        }
    }

    @Override
    public <T> Optional<T> queryOne(String sql, Function<Rows, T> mapper, Object... params) {
        List<T> rows = query(sql, mapper, params);
        if (rows.size() > 1) {
            throw new StoreException("Expected at most one row but got " + rows.size() + ": " + sql);
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    @Override
    public void afterCommit(Runnable callback) {
        afterCommit.add(callback);
    }

    /** 参数按 Java 类型绑;布尔存成整数,因为不是每家数据库都有同样的布尔列。 */
    private static void bind(PreparedStatement statement, Object[] params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object value = params[i];
            int index = i + 1;
            if (value == null) {
                statement.setNull(index, Types.NULL);
            } else if (value instanceof String s) {
                statement.setString(index, s);
            } else if (value instanceof Long n) {
                statement.setLong(index, n);
            } else if (value instanceof Integer n) {
                statement.setLong(index, n);
            } else if (value instanceof Boolean b) {
                statement.setLong(index, b ? 1 : 0);
            } else if (value instanceof byte[] bytes) {
                statement.setBytes(index, bytes);
            } else {
                throw new IllegalArgumentException("Cannot bind a " + value.getClass().getName()
                        + " (parameter " + index + "); use String, long, int, boolean, byte[] or null");
            }
        }
    }
}
