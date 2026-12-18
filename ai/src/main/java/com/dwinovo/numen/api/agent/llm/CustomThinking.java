package com.dwinovo.numen.api.agent.llm;

import java.util.regex.Pattern;

/**
 * 自定义思考值的唯一校验处:开关打开时玩家填的字符串就是发给模型思考强度的线上值。
 *
 * <p>值会被写进请求体的 JSON 字符串属性(始终走 Gson 的 {@code addProperty},不拼 JSON 文本);
 * 这里仍限制成一个普通 token,挡住控制字符、空白、引号、反斜杠、大括号、格式化码和超长输入,
 * 保证请求体、界面提示和日志里不会出现结构外的内容。
 *
 * <p>界面保存前用 {@link #valid} 报错;服务端解析档案(可能被手改)用 {@link #normalize},
 * 非法值一律当作关闭,退回 {@code AUTO_ONLY}。
 */
public final class CustomThinking {

    /** 最长 64 个字符,首字符是字母或数字;后续允许常见的 token 分隔符。 */
    private static final Pattern VALUE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._:-]{0,63}");

    private CustomThinking() {}

    /** 去首尾空白后的合法值;空串或非法值都返回空串(= 关)。 */
    public static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.strip();
        return VALUE.matcher(s).matches() ? s : "";
    }

    /** 非空且符合规则。空串(关)不算合法的“开启值”。 */
    public static boolean valid(String raw) {
        if (raw == null) return false;
        return VALUE.matcher(raw.strip()).matches();
    }
}
