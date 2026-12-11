package com.dwinovo.numen.api.db;

import com.dwinovo.numen.api.store.StoreException;

import java.sql.ResultSet;
import java.sql.SQLException;

/** {@link Rows} 在一个 {@link ResultSet} 当前行上的实现;把 {@link SQLException} 统一成 {@link StoreException}。 */
final class RowView implements Rows {

    private final ResultSet rs;

    RowView(ResultSet rs) {
        this.rs = rs;
    }

    @Override
    public boolean isNull(String column) {
        try {
            rs.getObject(column);
            return rs.wasNull();
        } catch (SQLException e) {
            throw failed(column, e);
        }
    }

    @Override
    public String getString(String column) {
        try {
            return rs.getString(column);
        } catch (SQLException e) {
            throw failed(column, e);
        }
    }

    @Override
    public long getLong(String column) {
        long value;
        boolean wasNull;
        try {
            value = rs.getLong(column);
            wasNull = rs.wasNull();
        } catch (SQLException e) {
            throw failed(column, e);
        }
        if (wasNull) {
            throw new StoreException("Column '" + column + "' is NULL but was read as a number");
        }
        return value;
    }

    @Override
    public int getInt(String column) {
        return Math.toIntExact(getLong(column));
    }

    @Override
    public boolean getBoolean(String column) {
        return getLong(column) != 0;
    }

    @Override
    public byte[] getBytes(String column) {
        try {
            return rs.getBytes(column);
        } catch (SQLException e) {
            throw failed(column, e);
        }
    }

    private static StoreException failed(String column, SQLException e) {
        return new StoreException("Cannot read column '" + column + "'", e);
    }
}
