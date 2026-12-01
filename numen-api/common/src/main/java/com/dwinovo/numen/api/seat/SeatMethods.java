package com.dwinovo.numen.api.seat;

/**
 * 座位上说的话:方法名与通知名,两端只认这里。座位是主人客户端上的大脑与服务端上的身体之间的唯一通道,说 JSON-RPC,
 * 装在一种 MC 自定义包里({@code SeatPayload})。每条消息的 {@code params} 里都带 {@code companion}(她的 UUID):
 * 一条连接上可以同时坐着她的主人创建的几只同伴的座位。
 */
public final class SeatMethods {

    private SeatMethods() {}

    // ---- 客户端 → 服务端(请求) ----

    /** 坐上她的座位:{@code companion}、{@code last_seq};答复是 {@link Opened}。只有她的创建者的连接坐得上。 */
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
    /** 收到第几号了:{@code companion}、{@code seq};之前的事件服务端不再留。 */
    public static final String EVENTS_ACK = "events/ack";
    /**
     * 开她当前的对话记录({@code companion}):答复是会话 id、最后一个整理边界起的行(按重放的顺序)、最后一行、当前目标的行,见 {@code Rows.Opening}。
     * 对话记录是服务端的,脑子在这里读它、往后写它。
     */
    public static final String CONVERSATION_OPEN = "conversation/open";
    /** 通知:往她的对话记录后面追加行({@code companion}、{@code conversation}、{@code rows}),按到达的顺序落盘。只有坐着她座位的连接能写。 */
    public static final String CONVERSATION_APPEND = "conversation/append";
    /** 通知:对话接着在一个新的会话里写(清空上下文):{@code companion}、{@code conversation}(客户端起的新 id);旧的一份留在原处。 */
    public static final String CONVERSATION_NEW = "conversation/new";
    /** 翻一页对话记录:{@code companion} 或会话印 {@code tag}、{@code cursor}、{@code limit};答复是 {@code History.Page}。她的主人表上的人能读。 */
    public static final String CONVERSATION_PAGE = "conversation/page";
    /** 订阅她的对话记录里新落盘的行:{@code companion};之后服务端推 {@link #CONVERSATION_ROWS}。她的主人表上的人能订阅。 */
    public static final String CONVERSATION_WATCH = "conversation/watch";
    /** 整份当前对话记录的原文(一行一条 JSON):{@code companion};答复 {@code {text}}。导出记忆用,坐着她座位的连接能读。 */
    public static final String CONVERSATION_READ = "conversation/read";

    // ---- 服务端 → 客户端 ----

    /** 通知:世界上的一件事,带序号、代数与她此刻的样子({@link SeatEvent})。 */
    public static final String EVENTS_NEW = "events/new";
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
