package com.dwinovo.numen.api.contact;

import com.dwinovo.numen.api.social.Message;
import com.dwinovo.numen.api.social.Party;

import java.util.Set;
import java.util.function.Consumer;

/**
 * 一次已经提交的改动要告诉人的话:联系人那一层只说发生了什么与牵涉哪几方({@code concerned}),谁收得到、怎么写成线上的样子由座位那一层定
 * (它在主线程上用名册把牵涉的各方换成人:{@link com.dwinovo.numen.api.social.Chats#viewers})。事务提交之后才交给 {@link Sink},回滚就不交。
 */
public sealed interface Notice {

    /** 牵涉的各方:聊天的成员(同伴由她的主人收),或已经是看得到它的人(人的主人就是他自己,所以两种写法收到的人一样)。 */
    Set<Party> concerned();

    /** 收一份通知的地方。 */
    interface Sink extends Consumer<Notice> {
    }

    /** 聊天里多了一条(话或事件),告诉此刻成员看得到它的人。 */
    record Posted(String chat, Message message, Set<Party> concerned) implements Notice {
        public Posted {
            concerned = Set.copyOf(concerned);
        }
    }

    /** 聊天的成员、设置、创建或删除变了,告诉变之前与变之后看得到它的人。 */
    record ChatChanged(String chat, Set<Party> concerned) implements Notice {
        public ChatChanged {
            concerned = Set.copyOf(concerned);
        }
    }

    /** 一方的已读往前走了。 */
    record ReadMoved(String chat, Party party, long seq, Set<Party> concerned) implements Notice {
        public ReadMoved {
            concerned = Set.copyOf(concerned);
        }
    }

    /** 申请的名单变了;牵涉的是发起人与每一边的决定者(变之前的与变之后的),都是人。 */
    record RequestsChanged(Set<Party> concerned) implements Notice {
        public RequestsChanged {
            concerned = Set.copyOf(concerned);
        }
    }
}
