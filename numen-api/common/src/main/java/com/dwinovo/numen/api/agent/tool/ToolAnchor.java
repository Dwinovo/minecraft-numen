package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.agent.memory.NoteBook;
import com.dwinovo.numen.api.agent.skill.SkillRegistry;

import java.util.UUID;

/**
 * 一次工具调用锚定的同伴,和她的大脑里工具要碰的几样东西:她的札记({@code Memory} 工具)、她的技能({@code Skill} 工具)、她向主人提的问题({@code AskUserQuestion} 工具)、服务端的 API 说明({@code ApiSearch} 工具)、她的联系人({@code ListContacts}、{@code ReadMessages}、{@code SendMessage} 工具)。这些是她的大脑的,
 * 由持有大脑的一方({@code LoopHost})给,工具不到任何静态的登记处去找。
 */
public interface ToolAnchor {

    /** 同伴的稳定 UUID。 */
    UUID entityUuid();

    /** 她的札记。 */
    NoteBook notes();

    /** 她的技能:自己的加随发布的。 */
    SkillRegistry skills();

    /** 向服务端查 API 的说明({@code ApiSearch} 工具):答复是写好的文字。 */
    java.util.concurrent.CompletableFuture<String> searchApi(String query, int maxResults);

    /** 她的联系人({@code ListContacts} 工具):答复是服务端写好的英文,被拒绝时 {@code refused} 为真。 */
    java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> listContacts();

    /** 读一个联系人的消息({@code ReadMessages} 工具);{@code before} 不往回翻是 null。读到的算她读过了。 */
    java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> readMessages(String contact, Long before, int limit);

    /** 发一条消息({@code SendMessage} 工具)。她这一轮是被哪条消息叫醒的由服务端记着,不在这里说。 */
    java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.contact.Reply> sendMessage(String to, String message, boolean everyone);

    /**
     * 留下一张工具要交给模型的图,返回写进工具结果信封的那一份({@link com.dwinovo.numen.api.agent.llm.ToolOutcome#success(String, java.util.List)}):
     * 这是"工具结果里的图"唯一的入口。图先过收图的门({@link com.dwinovo.numen.api.agent.llm.PictureGate}:超线的缩到线内,读不成图的不收),
     * 再起一个编号、经座位存进服务端的图片表,服务端答复存好了才完成(门不收、存不下都以失败收场),之后发请求时按编号从她手边的图取。
     */
    java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.agent.llm.KeptPicture> keepPicture(
            com.dwinovo.numen.api.agent.provider.Picture picture);

    /**
     * 向服务端要她身边(或她指定的目标身边)那一块世界的数据({@code Look} 工具拿它画图):拍不了的答
     * {@link com.dwinovo.numen.api.scene.SceneReply.Refused},不是失败。
     */
    java.util.concurrent.CompletableFuture<com.dwinovo.numen.api.scene.SceneReply> scene(
            com.dwinovo.numen.api.scene.SceneRequest request);

    /** 她向主人提的问题挂在这里({@code AskUserQuestion} 工具)。 */
    QuestionDesk questions();

    /** 主人此刻是经聊天渠道在对她说话(不在游戏面板前)。 */
    boolean channelVisit();
}
