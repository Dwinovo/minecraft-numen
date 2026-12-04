package com.dwinovo.numen.api.agent.goal;

import com.google.gson.JsonObject;

/**
 * 一个长期目标。
 *
 * <h2>它解决什么</h2>
 * 一轮对话说完就散了。目标是<b>跨轮次活着</b>的那一件事:她每停下来一次,客户端就把目标
 * 连同进度重新递到她面前,直到做完。
 *
 * <p>暂停是持久化的标记:不丢目标、评估进度或额度,只禁止自动续跑。明确恢复后从真实世界
 * 重新规划,不保存或重放程序执行栈。完成、明确取消、连续失败或额度耗尽才清除目标。
 *
 * <p>纯 JVM,不碰 Minecraft。
 */
public final class GoalState {

    /**
     * 一个目标最多推她这么多轮。
     *
     * <p>兜底,不是主要机制:想精确限制直接写进条件("挖 64 个铁锭,或者跑 20 轮就收工"),
     * 评估器判得出来。留这道硬线是因为她比命令行更容易陷进去,而主人可能根本没在看屏幕。
     *
     * <p>为什么是 30 而不是更大:她一轮的主请求是 18k~33k token(38 个工具的 schema +
     * 系统提示 + 全部历史),30 轮已经六十万起。到顶不是失败,是<b>停下来让主人看一眼</b>
     * 再决定要不要续——那比闷头烧下去有用。
     */
    public static final int MAX_GOAL_TURNS = 30;
    /** 目标正文上限。 */
    public static final int MAX_OBJECTIVE_CHARS = 4000;
    /** 评估器连着判这么多次"原地打转"就收工。 */
    public static final int STUCK_STREAK_TO_GIVE_UP = 2;

    private String objective;
    private long startedAt;
    private int turnsExecuted;
    private long tokensUsed;
    /** 评估器上一次给的理由。主人靠它知道"她接下来要朝什么努力",评估器靠它比出有没有进展。 */
    private String lastReason;
    /** 评估器连着判"原地打转"的次数。 */
    private int stuckStreak;
    private boolean paused;

    public boolean paused() { return paused; }

    public void setPaused(boolean paused) { this.paused = paused; }

    private GoalState() {}

    public static GoalState of(String objective, long nowMs) {
        GoalState g = new GoalState();
        String s = objective == null ? "" : objective.strip();
        g.objective = s.length() > MAX_OBJECTIVE_CHARS ? s.substring(0, MAX_OBJECTIVE_CHARS) : s;
        g.startedAt = nowMs;
        return g;
    }

    public String objective() {
        return objective;
    }

    public int turnsExecuted() {
        return turnsExecuted;
    }

    public long tokensUsed() {
        return tokensUsed;
    }

    /** 评估器上一次说还差什么;还没评过则 {@code null}。 */
    public String lastReason() {
        return lastReason;
    }

    public void setLastReason(String reason) {
        this.lastReason = reason == null || reason.isBlank() ? null : reason.strip();
    }

    /**
     * 记一次判词是不是"原地打转",返回该不该收工了。
     *
     * <p>要连着 {@value #STUCK_STREAK_TO_GIVE_UP} 次才算数:一轮没进展很正常(她可能正在
     * 走路),连着两轮都是同一堵墙才说明真过不去。
     *
     * <p>这个数是<b>评估器</b>判的,不是她自报——她报不准,前面验过。
     */
    public boolean noteStuck(boolean stuck) {
        stuckStreak = stuck ? stuckStreak + 1 : 0;
        return stuckStreak >= STUCK_STREAK_TO_GIVE_UP;
    }

    public int stuckStreak() {
        return stuckStreak;
    }

    /** 从设定到现在的墙钟时长,包含暂停时间。 */
    public long elapsedMs(long nowMs) {
        return Math.max(0L, nowMs - startedAt);
    }

    /** 续跑额度还有没有。 */
    public boolean hasTurnsLeft() {
        return turnsExecuted < MAX_GOAL_TURNS;
    }

    /** 记一轮续跑。 */
    public void countTurn() {
        turnsExecuted++;
    }

    /** 记一次请求烧掉的 token。 */
    public void addTokens(long n) {
        if (n > 0) {
            tokensUsed += n;
        }
    }

    // ---- 落盘 ----

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("objective", objective);
        o.addProperty("startedAt", startedAt);
        o.addProperty("turnsExecuted", turnsExecuted);
        o.addProperty("tokensUsed", tokensUsed);
        o.addProperty("stuckStreak", stuckStreak);
        o.addProperty("paused", paused);
        if (lastReason != null) {
            o.addProperty("lastReason", lastReason);
        }
        return o;
    }

    /** 从落盘记录还原;正文为空视为没有目标,返回 {@code null}。 */
    public static GoalState fromJson(JsonObject o) {
        if (o == null) {
            return null;
        }
        String objective = str(o, "objective");
        if (objective.isBlank()) {
            return null;
        }
        GoalState g = new GoalState();
        g.objective = objective;
        g.startedAt = num(o, "startedAt");
        g.turnsExecuted = (int) num(o, "turnsExecuted");
        g.tokensUsed = num(o, "tokensUsed");
        g.stuckStreak = (int) num(o, "stuckStreak");
        g.paused = o.has("paused") && o.get("paused").getAsBoolean();
        g.lastReason = o.has("lastReason") && !o.get("lastReason").isJsonNull()
                ? o.get("lastReason").getAsString() : null;
        return g;
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    private static long num(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? Math.max(0L, o.get(key).getAsLong()) : 0L;
    }
}
