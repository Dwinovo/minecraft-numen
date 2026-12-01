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
    /** 跑一段程序:{@code companion}、{@code generation}、{@code program}、{@code code}、{@code keeper};答复是 {@link ProgramResult}。 */
    public static final String PROGRAM_RUN = "program/run";
    /** 叫程序停在调用之间:{@code companion}、{@code program}、{@code why}。 */
    public static final String PROGRAM_INTERRUPT = "program/interrupt";
    /** 当场切断程序:{@code companion}、{@code program}、{@code stop_body}。 */
    public static final String PROGRAM_CUT = "program/cut";
    /** 叫停身体上在跑的活:{@code companion};答复是停下之后她的样子({@link SeatState})。 */
    public static final String BODY_STOP = "body/stop";
    /** 她此刻的样子({@code <runtime_state>})与游戏刻:{@code companion}。 */
    public static final String STATE_GET = "state/get";
    /** 查 API 的说明(工具 {@code ApiSearch}):{@code companion}、{@code query}、{@code max_results};答复 {@code {text}}。 */
    public static final String API_SEARCH = "api/search";
    /** 她要说的话,由服务端在 {@code spoken} 说的地方说出来:{@code companion}、{@code text}、{@code spoken}(见 {@code Spoken#toJson})。 */
    public static final String SAY = "say";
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
    /** 翻一页对话记录:{@code companion} 或会话印 {@code tag}、{@code cursor}、{@code limit};答复是 {@code History.Page}。她的主人表上的人能读。 */
    public static final String CONVERSATION_PAGE = "conversation/page";
    /** 订阅她的对话记录里新落盘的行:{@code companion};之后服务端推 {@link #CONVERSATION_ROWS}。她的主人表上的人能订阅。 */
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
    /** 整份当前对话记录的原文(一行一条 JSON):{@code companion};答复 {@code {text}}。导出记忆用,坐着她座位的连接能读。 */
    public static final String CONVERSATION_READ = "conversation/read";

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
    public static final String CHAT_WORKING = "chat/working";
    /** 通知:队列满了,这几条被挤出去了:{@code companion}、{@code seqs}。 */
    public static final String EVENTS_DROPPED = "events/dropped";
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
