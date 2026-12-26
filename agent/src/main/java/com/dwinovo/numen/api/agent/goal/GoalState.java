package com.dwinovo.numen.api.agent.goal;

import com.dwinovo.numen.api.agent.llm.Rows;
import com.google.gson.JsonObject;

/**
 * 一个长期目标。
 *
 * <h2>它解决什么</h2>
 * 一轮对话说完就散了。目标是<b>跨轮次活着</b>的那一件事:她每停下来一次,另一次调用判它做没做完,没做完就把还差什么递到她面前,
 * 直到做完。
 *
 * <h2>它在哪</h2>
 * 目标是对话记录里的行({@code goal_status}):设定与清除各写一条,每次判定写一条,当前目标就是记录里最后一条的状态。
 * 这里只是大脑读了它之后手里的样子,不另落盘。
 *
 * 暂停时保留条件、上次判定、轮数与用量，直到主人明确继续。
 *
 * <p>纯 JVM,不碰 Minecraft。
 */
public final class GoalState {

    /** 目标正文上限。 */
    public static final int MAX_OBJECTIVE_CHARS = 4000;

    private String objective;
    private long startedAt;
    private int turnsExecuted;
    private long tokensUsed;
    private boolean paused;

    public boolean paused() { return paused; }
    void pause(boolean value) { paused = value; }
    /** 评估器上一次给的理由。主人靠它知道"她接下来要朝什么努力",评估器靠它比出有没有进展。 */
    private String lastReason;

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

    /** 从设定到现在的自然时间，包括暂停。 */
    public long elapsedMs(long nowMs) {
        return Math.max(0L, nowMs - startedAt);
    }

    /** 记一轮续跑。 */
    public void countTurn() {
        if (turnsExecuted < Integer.MAX_VALUE) turnsExecuted++;
    }

    /** 记一次请求烧掉的 token。 */
    public void addTokens(long n) {
        if (n > 0) {
            tokensUsed += Math.min(Long.MAX_VALUE - tokensUsed, n);
        }
    }

    /** 兼容没有暂停状态与用量的旧记录。 */
    public static GoalState restored(Rows.Goal goal) {
        GoalState g = of(goal.condition(), goal.since());
        g.turnsExecuted = goal.rounds();
        g.tokensUsed = goal.tokens();
        g.paused = goal.paused();
        g.setLastReason(goal.reason());
        return g;
    }

    // ---- 上线的样子 ----

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("objective", objective);
        o.addProperty("startedAt", startedAt);
        o.addProperty("turnsExecuted", turnsExecuted);
        o.addProperty("tokensUsed", tokensUsed);
        if (paused) o.addProperty("paused", true);
        if (lastReason != null) {
            o.addProperty("lastReason", lastReason);
        }
        return o;
    }

    /** 从 {@link #toJson} 还原;正文为空视为没有目标,返回 {@code null}。 */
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
        g.turnsExecuted = (int) Math.min(Integer.MAX_VALUE, num(o, "turnsExecuted"));
        g.tokensUsed = num(o, "tokensUsed");
        g.paused = o.has("paused") && o.get("paused").isJsonPrimitive()
                && o.getAsJsonPrimitive("paused").isBoolean() && o.get("paused").getAsBoolean();
        g.lastReason = o.has("lastReason") && !o.get("lastReason").isJsonNull()
                ? o.get("lastReason").getAsString() : null;
        return g;
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : "";
    }

    private static long num(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() && o.get(key).getAsJsonPrimitive().isNumber()
                ? Math.max(0L, o.get(key).getAsLong()) : 0L;
    }
}
