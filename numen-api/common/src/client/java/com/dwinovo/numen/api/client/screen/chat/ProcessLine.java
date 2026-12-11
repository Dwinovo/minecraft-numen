package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.agent.provider.LlmToolCall;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 她连着的思考与工具调用(中间没开口)读成一段"过程":每一步是一次思考、一次调用,或者一段等模型的间隙,各有开始与结束的时刻。
 * 等模型也是她在干活的一步:话刚发出去、一次调用刚做完到模型下一次回话之前,这段过程都还活着。
 * 对话流把它画成一行安静的字,点开是按先后串起的步骤线;这里只管读出来的事实——一步用了多久、哪一步还在跑、
 * 最后一步成没成、整段用了多久、一次调用写的程序——不碰 Minecraft,单元测试直接喂步骤。
 *
 * <p>时刻都来自对话记录里每条记录本来带的时间戳,不另记:思考是它前一条记录到这一轮的间隔,调用是发出到结果回来的间隔,
 * 还在跑的一步用此刻减去它开始的时刻。成败只认 {@code ToolOutcome.failed},由调用方带进来,这里不猜字符串。
 *
 * <p>用了多久说的是她自己用掉的时间:她在等主人的时段({@link Wait})不算,一步里、一整段里都扣掉。哪些时段是在等主人
 * 由调用方给,这里只做扣除。
 */
public final class ProcessLine {

    private ProcessLine() {}

    /**
     * 过程里的一步。思考的 {@code call} 为 null、{@code receipt} 为 null;调用的 {@code thought} 为 null;
     * 等模型的那一步两样都是 null——它还没有内容,模型回了话就由回来的思考或调用接上。
     *
     * @param thought 思考正文
     * @param call    这次调用
     * @param start   开始的时刻(毫秒);0 = 记录里没有时刻,这一步不计秒数
     * @param end     结束的时刻;0 = 没有(还在跑,或永远等不到结果)
     * @param running 还在跑(在流出来的思考、派发器还攥着的调用、还在等的模型)
     * @param failed  这次调用失败了(被打断、死了也算)
     * @param receipt 这次调用的结果原文;还没有是 null
     */
    public record Step(String thought, LlmToolCall call, long start, long end, boolean running, boolean failed,
                       String receipt) {

        /** 一次落了库的思考:从它前一条记录到这一轮。 */
        public static Step thought(String text, long start, long end) {
            return new Step(text, null, start, end, false, false, null);
        }

        /** 还在往外流的思考:从它前一条记录起。 */
        public static Step liveThought(String text, long start) {
            return new Step(text, null, start, 0, true, false, null);
        }

        /** 她正等着模型回话:从它前一条记录(主人那句话、上一次调用的结果)起。 */
        public static Step awaiting(long start) {
            return new Step(null, null, start, 0, true, false, null);
        }

        /** 一次调用:从发出的那一轮到结果回来;还没有结果时 {@code end} 是 0。 */
        public static Step call(LlmToolCall call, long start, long end, boolean running, boolean failed, String receipt) {
            return new Step(null, call, start, end, running, failed, receipt);
        }

        public boolean isCall() {
            return call != null;
        }

        /** 这一步是在等模型:没有可以列出来的内容。 */
        public boolean awaiting() {
            return call == null && thought == null;
        }

        /** 这一步她用了多少毫秒:在跑的算到此刻,等主人的时段不算;没有开始时刻、或结束了却没留下结束时刻的算 0。 */
        public long millis(long now, List<Wait> waits) {
            if (start <= 0) return 0;
            return worked(start, running ? now : end, waits, now);
        }
    }

    /**
     * 她在等主人的一段时间:主人在答她的提问,或者在点一张许可。
     *
     * @param end 等到的时刻;0 = 还在等
     */
    public record Wait(long start, long end) {

        /** 这一步从头到尾都在等主人(一次要主人作答的调用)。 */
        public static Wait during(Step step) {
            return new Wait(step.start(), step.running() ? 0 : Math.max(step.start(), step.end()));
        }
    }

    /** {@code from} 到 {@code until} 之间她自己用掉的毫秒:扣掉落在这段里的等主人的时段,几段叠着的只扣一次。 */
    static long worked(long from, long until, List<Wait> waits, long now) {
        if (until <= from) return 0;
        List<long[]> inside = new ArrayList<>();
        for (Wait w : waits) {
            long a = Math.max(from, w.start()), b = Math.min(until, w.end() > 0 ? w.end() : now);
            if (b > a) inside.add(new long[] {a, b});
        }
        inside.sort(Comparator.comparingLong(span -> span[0]));
        long waited = 0, covered = from;
        for (long[] span : inside) {
            if (span[1] > covered) {
                waited += span[1] - Math.max(covered, span[0]);
                covered = span[1];
            }
        }
        return until - from - waited;
    }

    /** 这段过程里的调用,按先后。 */
    public static List<Step> calls(List<Step> steps) {
        return steps.stream().filter(Step::isCall).toList();
    }

    /** 有没有调用:收起时写"已处理"还是"已思考"。 */
    public static boolean hasCalls(List<Step> steps) {
        return steps.stream().anyMatch(Step::isCall);
    }

    /** 眼下在做的那一步:还在流的思考或还在等的模型(总是最后一步)先,否则第一个还在跑的调用;都收了是 null。 */
    public static Step current(List<Step> steps) {
        Step last = steps.get(steps.size() - 1);
        if (!last.isCall() && last.running()) return last;
        for (Step s : steps) {
            if (s.isCall() && s.running()) return s;
        }
        return null;
    }

    /** 最后一步是不是失败的调用:中途失败、后来成了的不算。 */
    public static boolean lastFailed(List<Step> steps) {
        Step last = steps.get(steps.size() - 1);
        return last.isCall() && last.failed();
    }

    /**
     * 整段她用了多少毫秒:从这段过程开始的那一刻到最后一步结束(最后一步还在跑就算到此刻),等主人的时段不算。
     *
     * @param since 这段过程开始的时刻——它前面那条记录(主人那句话、她自己上一句话)的时刻:她从那时起就在等模型,
     *              不是从第一次调用发出才算;0 = 记录里没有时刻,整段不计时
     */
    public static long totalMillis(long since, List<Step> steps, long now, List<Wait> waits) {
        if (since <= 0) return 0;
        Step last = steps.get(steps.size() - 1);
        long until = last.running() ? now : last.end() > 0 ? last.end() : last.start();
        return worked(since, until, waits, now);
    }

    /** 毫秒读作整秒(向下取整,走动的秒数与定格的秒数同一个读法)。 */
    public static long seconds(long millis) {
        return millis / 1000;
    }

    /** 这段思考的第一句(收起那一行上露出的):跳过开头的空行,没有内容是空串。 */
    public static String firstLine(String thought) {
        for (String line : thought.split("\\R")) {
            if (!line.isBlank()) return line.strip();
        }
        return "";
    }
}
