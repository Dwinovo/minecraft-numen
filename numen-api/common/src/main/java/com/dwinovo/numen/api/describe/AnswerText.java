package com.dwinovo.numen.api.describe;

import com.dwinovo.numen.script.ScriptEngine;

import java.util.Map;

/**
 * 问一圈得到的回答({@link Descriptions#of})写成一行短话:{@code id{"字段":值,…}},没人说话就只有 id。清单、回执里一行要写下很多样东西的
 * 地方用它。字段的写法就是给她看的值的写法({@link ScriptEngine#display}:紧凑的 JSON,整个写出,不折叠),这里没有自己的一套;
 * 它不认识任何一个字段,回答者说什么就照着写什么。
 */
public final class AnswerText {

    private AnswerText() {}

    /**
     * @param id     这样东西的 id
     * @param fields 回答者们说的字段:字段名到值
     */
    public static String of(String id, Map<String, Object> fields) {
        return fields.isEmpty() ? id : id + ScriptEngine.IN_USE.display(fields);
    }
}
