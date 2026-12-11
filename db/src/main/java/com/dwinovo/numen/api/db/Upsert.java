package com.dwinovo.numen.api.db;


import java.util.ArrayList;
import java.util.List;

/**
 * "有就改、没有就插":各家数据库的写法不一样,这里只用通用的两句——先 UPDATE,没碰到行再 INSERT。
 * 写只有车道这一条,所以两句之间没有别人。各部件"按键放进去"的操作、版本表记版本,都走这一处。
 */
public final class Upsert {

    private final String table;
    private final List<String> keyColumns = new ArrayList<>();
    private final List<Object> keyValues = new ArrayList<>();
    private final List<String> valueColumns = new ArrayList<>();
    private final List<Object> values = new ArrayList<>();

    private Upsert(String table) {
        this.table = table;
    }

    public static Upsert into(String table) {
        return new Upsert(table);
    }

    /** 主键的一列;定位已有的那一行靠它们。 */
    public Upsert key(String column, Object value) {
        keyColumns.add(column);
        keyValues.add(value);
        return this;
    }

    /** 主键之外的一列;已有的行里这一列被换成新值。 */
    public Upsert set(String column, Object value) {
        valueColumns.add(column);
        values.add(value);
        return this;
    }

    public void apply(Tx tx) {
        String update = "UPDATE " + table + " SET " + String.join(" = ?, ", valueColumns) + " = ? WHERE "
                + String.join(" = ? AND ", keyColumns) + " = ?";
        List<Object> updateParams = new ArrayList<>(values);
        updateParams.addAll(keyValues);
        if (tx.update(update, updateParams.toArray()) > 0) {
            return;
        }
        List<String> columns = new ArrayList<>(keyColumns);
        columns.addAll(valueColumns);
        List<Object> insertParams = new ArrayList<>(keyValues);
        insertParams.addAll(values);
        tx.update("INSERT INTO " + table + " (" + String.join(", ", columns) + ") VALUES ("
                + "?, ".repeat(columns.size() - 1) + "?)", insertParams.toArray());
    }
}
