package com.dwinovo.numen.api.agent.llm;

/**
 * 工具结果信封里对一张图的引用:编号加媒体类型。字节不在信封里也不在历史里,发出前才按编号取({@link Pictures})。
 *
 * @param id        图的编号,同一张图永远是同一个编号
 * @param mediaType 媒体类型,如 {@code image/png}
 */
public record PictureRef(String id, String mediaType) {}
