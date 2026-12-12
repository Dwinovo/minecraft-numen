package com.dwinovo.numen.api.agent.llm;

/**
 * 一张已经留下的图:过了收图的门({@link PictureGate})、存进了图片表。
 *
 * @param ref  写进工具结果信封的引用
 * @param note 过门时被缩过大小的,说给模型的一句;没缩是空串。{@link ToolOutcome#success(String, java.util.List)} 把它接在结果的文字后面
 */
public record KeptPicture(PictureRef ref, String note) {}
