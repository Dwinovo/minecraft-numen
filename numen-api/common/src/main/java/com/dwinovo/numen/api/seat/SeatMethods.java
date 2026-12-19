package com.dwinovo.numen.api.seat;

/**
 * 座位上说的话:方法名与通知名,两端只认这里。座位是主人客户端上的大脑与服务端上的身体之间的唯一通道,说 JSON-RPC,
 * 装在一种 MC 自定义包里({@code SeatPayload})。每条消息的 {@code params} 里都带 {@code companion}(她的 UUID):
 * 一条连接上可以同时坐着她的主人创建的几只同伴的座位。
 */
public final class SeatMethods {

    private SeatMethods() {}

    // ---- 客户端 → 服务端(请求) ----

    /**
     * 坐上她的座位:{@code companion};答复是 {@link Opened}——她此刻的全部状态:代数、目录版本、对话记录要重放的行(没有会话先起一个)、
     * 队列里的全部条目、记忆的索引(不带正文)、主人给她定的日程。只有她的创建者的连接坐得上;每次坐上(含重连)都是整份状态,客户端以它为准。
     */
    public static final String SEAT_OPEN = "seat/open";
    /** 她能做什么(目录),按注册表现取:{@code companion};答复见 {@code SeatCatalog}。 */
    public static final String CATALOG_GET = "catalog/get";
    /**
     * 跑一段程序:{@code companion}、{@code generation}、{@code program}、{@code code}、{@code description}。服务端受理就答复
     * {@code {accepted: true}},结局之后经 {@link #PROGRAM_ENDED} 到;没受理(并发上限、同伴不在)答复 {@code {accepted: false}} 加一份
     * {@link ProgramResult}(没能开跑的回执),不再有 {@link #PROGRAM_ENDED};代数对不上是错误。
     */
    public static final String PROGRAM_RUN = "program/run";
    /** 当场切断程序:{@code companion}、{@code program}、{@code stop_body}。 */
    public static final String PROGRAM_CUT = "program/cut";
    /** 叫停身体上在跑的活:{@code companion};答复是停下之后她的样子({@link SeatState})。 */
    public static final String BODY_STOP = "body/stop";
    /** 她此刻的样子({@code <runtime_state>})与游戏刻:{@code companion}。 */
    public static final String STATE_GET = "state/get";
    /** 查 API 的说明(工具 {@code ApiSearch}):{@code companion}、{@code query}、{@code max_results};答复 {@code {text}}。 */
    public static final String API_SEARCH = "api/search";
    /** 通知:一次 run 开始了:{@code companion}、{@code run}(这一次的编号,同一只同伴内递增)。 */
    public static final String RUN_STARTED = "run/started";
    /** 通知:一次 run 收了:{@code companion}、{@code run}、{@code outcome}({@code DONE}、{@code FAILED}、{@code HALTED})、{@code reason}。 */
    public static final String RUN_ENDED = "run/ended";
    /**
     * 通知:往她的对话记录后面追加行({@code companion}、{@code conversation}、{@code rows}、{@code consumed}),一个事务里写进去:
     * {@code consumed} 是这些行消化掉的队列条目的编号,和行一起进、一起不进。只有坐着她座位的连接能写。
     */
    public static final String CONVERSATION_APPEND = "conversation/append";
    /** 通知:对话接着在一个新的会话里写(清空上下文):{@code companion}、{@code conversation}(客户端起的新 id)、{@code consumed}(同上);旧的一份留在原处。 */
    public static final String CONVERSATION_NEW = "conversation/new";
    /** 翻一页对话记录:{@code companion}、{@code cursor}、{@code limit};答复是 {@code History.Page}。她的主人能读。 */
    public static final String CONVERSATION_PAGE = "conversation/page";
    /** 订阅她的对话记录里新落盘的行:{@code companion};之后服务端推 {@link #CONVERSATION_ROWS}。她的主人能订阅。 */
    public static final String CONVERSATION_WATCH = "conversation/watch";
    /** 通知:这几条队列条目没有伴随任何行就离开了队列:{@code companion}、{@code consumed}。只有坐着她座位的连接能说。 */
    public static final String QUEUE_CONSUME = "queue/consume";
    /**
     * 存几条话进她的队列:{@code companion}、{@code entries}(每条 {@code type}、{@code text}、{@code ts}、{@code urgent}、{@code speaker});
     * 答复是 {@code {seqs}}。存下的条目和服务端自己发的事一样经 {@link #EVENTS_NEW} 回到客户端。只有坐着她座位的连接能存。
     */
    public static final String QUEUE_PUSH = "queue/push";
    /** 通知:放进一条记忆(整条,同名的换掉):{@code companion}、{@code memory}({@code name}、{@code description}、{@code type}、{@code day}、{@code content})。只有坐着她座位的连接能写。 */
    public static final String MEMORY_PUT = "memory/put";
    /** 通知:忘掉一条记忆:{@code companion}、{@code name}。 */
    public static final String MEMORY_FORGET = "memory/forget";
    /** 通知:全忘了:{@code companion}。 */
    public static final String MEMORY_CLEAR = "memory/clear";
    /** 一条记忆的整条(要正文才问):{@code companion}、{@code name};答复 {@code {memory}},没有这一条是空对象。 */
    public static final String MEMORY_GET = "memory/get";
    /** 她全部的记忆,带正文:{@code companion};答复 {@code {memories}}。导出用。 */
    public static final String MEMORY_ALL = "memory/all";
    /**
     * 旧文件里的记忆交上来:{@code companion}、{@code memories}。她在服务端还没有任何记忆才收,有了一条也不收;答复 {@code {taken}} 说收了几条。
     */
    public static final String MEMORY_HANDOVER = "memory/handover";
    /**
     * 存一条她的主人给她定的日程(新增或改):{@code companion}、{@code id}(没有是新增)、{@code words}、{@code every}(游戏刻);
     * 答复 {@code {schedule}}(存下的那一条),或 {@code {refused}}(办不成的原因)。只有坐着她座位的连接能存。
     */
    public static final String SCHEDULE_PUT = "schedule/put";
    /** 删一条日程:{@code companion}、{@code id};答复 {@code {existed}}。 */
    public static final String SCHEDULE_DELETE = "schedule/delete";
    /**
     * 旧文件里的日程交上来:{@code companion}、{@code schedules}(每条 {@code id}、{@code words}、{@code every}、{@code due})。
     * 服务端还没有主人给她定的日程才收,有了一条也不收;答复 {@code {taken, schedules}}(收了几条、此刻全部的日程)。
     */
    public static final String SCHEDULE_HANDOVER = "schedule/handover";
    /** 她的联系人(工具 {@code ListContacts}):{@code companion};答复 {@code {text}},或被拒绝时 {@code {refused}}(写给她读的英文),另带 {@code unread_contacts}:此刻她有几段聊天有没读的话。只有坐着她座位的连接能问。 */
    public static final String CONTACTS_LIST = "contacts/list";
    /**
     * 读一个联系人的消息(工具 {@code ReadMessages}):{@code companion}、{@code contact}、{@code before}(可没有)、{@code limit};
     * 答复同 {@link #CONTACTS_LIST}。读到的算她读过了。
     */
    public static final String CONTACTS_READ = "contacts/read";
    /** 发一条消息(工具 {@code SendMessage}):{@code companion}、{@code to}、{@code message}、{@code everyone}(可没有);答复同 {@link #CONTACTS_LIST}。 */
    public static final String CONTACTS_SEND = "contacts/send";
    /**
     * 存一张图进她此刻在写的那个会话:{@code companion}、{@code id}(图的编号,全库唯一)、{@code media}(如 {@code image/jpeg})、{@code data}(base64);
     * 答复空对象。引用它的行要在它之后追加,连接有序,所以行落盘时图已经在了。只有坐着她座位的连接能存;编号已有、一张超过上限({@code PictureGate.MAX_BYTES},收图那道门的线)
     * 都是错误。
     */
    public static final String PICTURE_PUT = "picture/put";
    /**
     * 按编号取一张图:{@code companion}、{@code id};答复 {@code {media, data}}(data 是 base64),不是她的会话里的图(或没有这个编号)答空对象,
     * 不说它存不存在。她的主人能取。
     */
    public static final String PICTURE_GET = "picture/get";
    /**
     * 要她身边(或她指定的目标身边)那一块世界的数据,拿去画图:{@code companion}、{@code target}(可没有:代号或 {@code "x y z"})、
     * {@code view}(可没有:{@code behind}、{@code above}、{@code eyes})、{@code range}(可没有);写法与取值见 {@code SceneRequest}。
     * 答复二选一:{@code {scene}}(编码好的场景,{@code Scene.decode} 读回)或 {@code {refused}}(写给她读的英文,说拍不了的原因,
     * 参数不合规也在内)。答复时她闲着就会看一眼。要坐着她的座位。
     */
    public static final String SCENE_GET = "scene/get";
    /** 整份当前对话记录的原文(一行一条 JSON):{@code companion};答复 {@code {text}}。导出记忆用,坐着她座位的连接能读。 */
    public static final String CONVERSATION_READ = "conversation/read";

    // ---- 人的客户端 → 服务端(请求):不要座位,做事的永远是这条连接自己的玩家,不由参数说 ----
    // 拒绝是错误码 SeatErrors.REFUSED,错误的 message 就是拒绝的原因代码(social 的 Reason 的名字);下面说的"一方"是 {kind, id},kind 为 person 或 companion。

    /** 他看得到的每一段聊天(他是成员的,与他的同伴是成员的):答复 {@code {chats}},每项的样子见 {@code PeopleJson#chat};每个成员除了一方的三项还带 {@code read}(读到第几条)。 */
    public static final String CHATS_LIST = "chats/list";
    /** 翻一页消息:{@code chat}、{@code before}(可没有)、{@code limit};答复 {@code {messages, more}}。看得到这段聊天的人能翻。 */
    public static final String CHATS_PAGE = "chats/page";
    /** 说一句:{@code chat}、{@code text}、{@code everyone}(可没有)、{@code mentions}(一方的数组,可没有);答复 {@code {seq}}。他得是成员;点名是客户端给的数据,服务端不解析正文。 */
    public static final String CHATS_SEND = "chats/send";
    /**
     * 标已读:{@code chat}、{@code seq};答复 {@code {read}}(他现在读到哪,只往前)。同一个名字也是服务端推的通知(方向相反):
     * 一方的已读往前走了——{@code chat}、{@code party}、{@code seq},发给看得到这段聊天的人。
     */
    public static final String CHATS_READ = "chats/read";
    /** 撤掉一个联系人(两方的聊天):{@code chat}。 */
    public static final String CHATS_REMOVE = "chats/remove";
    /** 他的申请:答复 {@code {awaiting, started}}。 */
    public static final String REQUESTS_LIST = "requests/list";
    /** 替他的一只同伴加联系人:{@code companion}、{@code other}(一方);答复 {@code {request}}(还在等就有,当场成了就没有)。 */
    public static final String REQUESTS_CONTACT = "requests/contact";
    /** 点头:{@code id}。 */
    public static final String REQUESTS_ACCEPT = "requests/accept";
    /** 拒绝:{@code id}。 */
    public static final String REQUESTS_DECLINE = "requests/decline";
    /** 发起人撤回:{@code id}。 */
    public static final String REQUESTS_CANCEL = "requests/cancel";
    /** 建群:{@code name};答复 {@code {chat}}。 */
    public static final String GROUPS_CREATE = "groups/create";
    /** 拉一个人进群:{@code chat}、{@code person};答复同 {@link #REQUESTS_CONTACT}。 */
    public static final String GROUPS_INVITE = "groups/invite";
    /** 带他的同伴进群:{@code chat}、{@code companion};答复同 {@link #REQUESTS_CONTACT}。 */
    public static final String GROUPS_BRING = "groups/bring";
    /** 退群:{@code chat}。 */
    public static final String GROUPS_LEAVE = "groups/leave";
    /** 移出一方:{@code chat}、{@code target}(一方)。 */
    public static final String GROUPS_REMOVE = "groups/remove";
    /** 转让群主:{@code chat}、{@code to}(一个人的编号)。 */
    public static final String GROUPS_TRANSFER = "groups/transfer";
    /** 改群的设置:{@code chat},与 {@code name}、{@code responder}({@code {mode, lead?}},mode 为 lead、everyone、mentions)、{@code approval} 里给了的几项。 */
    public static final String GROUPS_SETTINGS = "groups/settings";
    /** 解散群:{@code chat}。 */
    public static final String GROUPS_DISSOLVE = "groups/dissolve";
    /** 这个服务器按这个名字认识的人(在线的与记着的,不去网上查):{@code name};答复 {@code {people}}(一方的数组)。 */
    public static final String PEOPLE_FIND = "people/find";

    // ---- 服务端 → 人的客户端(通知):事务提交之后,发给此刻连着的、牵涉到的人 ----

    /** 聊天里多了一条(话或事件):{@code chat}、{@code message};发给看得到这段聊天的人。 */
    public static final String CHATS_MESSAGE = "chats/message";
    /** 聊天的成员、设置、创建或删除变了:{@code chat};发给变之前与变之后看得到它的人,客户端重新列。 */
    public static final String CHATS_CHANGED = "chats/changed";
    /** 申请的名单变了:发给发起人与每一边的决定者,客户端重新列。 */
    public static final String REQUESTS_CHANGED = "requests/changed";

    // ---- 服务端 → 客户端 ----

    /**
     * 通知:队列里新存了一条事件,带编号、代数与时刻({@link SeatEvent});另带 {@code unread_contacts}:她此刻有几段聊天有没读的话,
     * 队列里已经等着一条指针的不算。指着消息的事件发来的是展开之后的样子。
     */
    public static final String EVENTS_NEW = "events/new";
    /**
     * 通知:她这一轮是为一段聊天里的消息在忙(或不再忙了):{@code companion}、{@code chat}(聊天的编号)、{@code working}。发给那段聊天里此刻连着的成员,
     * 不带内容。
     */
    public static final String CHATS_WORKING = "chats/working";
    /** 通知:队列满了,这几条被挤出去了:{@code companion}、{@code seqs}。 */
    public static final String EVENTS_DROPPED = "events/dropped";
    /** 通知:一段受理了的程序结束了:{@code companion} 加一份 {@link ProgramResult}(结局与结局那一刻她的样子)。 */
    public static final String PROGRAM_ENDED = "program/ended";
    /**
     * 通知:这条连接不再坐她的座位,不是它自己要走的:{@code companion}、{@code reason}({@code displaced} 被别的连接顶替,{@code write_failed}
     * 它的追加没能落进数据库)。收到的一端像断线重连一样处理这一只同伴:大脑放掉,重新 {@link #SEAT_OPEN},按服务端答的状态接着。
     */
    public static final String SEAT_LOST = "seat/lost";
    /** 通知:目录变了(插件、{@code /reload}),再取一次:{@code companion}、{@code catalog}(新的目录版本)。 */
    public static final String CATALOG_CHANGED = "catalog/changed";
    /** 通知:订阅了的对话记录里新落盘的行:{@code companion}、{@code conversation}(此刻的会话 id)、{@code rows}。 */
    public static final String CONVERSATION_ROWS = "conversation/rows";
    /** 请求:程序里只有主人客户端答得了的函数:{@code companion}、{@code function}、{@code args};答复是那次调用的 {@code ApiReply}。 */
    public static final String CLIENT_CALL = "client/call";
}
