package com.dwinovo.numen.api.agent.conversation;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * 一句话里的 {@code @名字}:认出它喊的是哪些人,给出它在原文里的区间,并给出补全词。服务端读她发出的消息里的 {@code @名字},
 * 面板补全与画亮也用这一份匹配,所以补出来的、画亮的,正是话里一写就喊得到的。谁因此醒来不在这里决定。
 *
 * <h2>为什么不做子串匹配</h2>
 * 名字互为前缀会误判:{@code @Anna} 里含着 {@code Ann}。所以长名字先匹配,吃掉的那一段不再参与,
 * 而且 {@code @} 后面那个名字必须整个对上——后面不能紧跟着字母或数字。
 *
 * <p>两个名字相同的人,喊那个名字就是把她们都喊上:名字不是唯一的,按顺序任挑一个是任意的。
 *
 * <p>纯 JVM,不碰 Minecraft。
 */
public final class Mentions {

    /** 一个候选收件人:同伴的 UUID 和她在界面上的名字。 */
    public record Member(UUID uuid, String name) {}

    private Mentions() {}

    /** 喊一个名字的写法:匹配认的、补全给的、面板画亮的都是这一个拼法。 */
    public static String word(String name) {
        return "@" + name;
    }

    /** 这些成员的补全词(每个名字一个,重名的只一个),按成员顺序。 */
    public static List<String> words(List<Member> members) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (Member m : members) {
            if (m != null && m.name() != null && !m.name().isBlank()) {
                out.add(word(m.name()));
            }
        }
        return List.copyOf(out);
    }

    /** 话里被 {@code @} 到的一段:{@code [start, end)} 是原文里的区间,{@code whom} 是这个名字喊到的那些。 */
    public record Span(int start, int end, List<UUID> whom) {}

    /** 话里 {@code @} 到了谁,按出现先后。 */
    public static List<UUID> mentioned(String text, List<Member> members) {
        LinkedHashSet<UUID> out = new LinkedHashSet<>();
        for (Span s : spans(text, members)) {
            out.addAll(s.whom());
        }
        return List.copyOf(out);
    }

    /**
     * 话里所有 {@code @名字} 的区间,按出现先后。路由用它定谁醒,面板用它把名字画亮——同一份匹配,
     * 亮的正好是会醒的。
     *
     * <p>长名字先试,匹配掉的区间不再参与——{@code @Anna} 因此不会又被 {@code Ann} 认领一次。
     */
    public static List<Span> spans(String text, List<Member> members) {
        if (text == null || text.isEmpty() || members == null || members.isEmpty()) {
            return List.of();
        }
        String haystack = text.toLowerCase(Locale.ROOT);
        boolean[] eaten = new boolean[haystack.length()];

        // 先按名字归拢:两只同伴同名时,喊那个名字就是把她们都喊上——总比按成员顺序
        // 任选一只好,那个"第一只"完全是任意的。
        Map<String, List<UUID>> byName = new LinkedHashMap<>();
        for (Member m : members) {
            if (m == null || m.name() == null || m.name().isBlank()) {
                continue;
            }
            byName.computeIfAbsent(m.name().toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                    .add(m.uuid());
        }
        // 长名字先试,吃掉的那一段不再参与——@Anna 因此不会又被 @Ann 认领一次
        List<String> names = new ArrayList<>(byName.keySet());
        names.sort(Comparator.comparingInt(String::length).reversed());

        // 位置 → 那一段,用来还原"话里出现的先后"
        Map<Integer, Span> hits = new java.util.TreeMap<>();
        for (String name : names) {
            String needle = word(name);
            int from = 0;
            while (true) {
                int at = haystack.indexOf(needle, from);
                if (at < 0) {
                    break;
                }
                from = at + 1;
                int end = at + needle.length();
                if (chewed(eaten, at, end) || glued(haystack, end)) {
                    continue;
                }
                for (int i = at; i < end; i++) {
                    eaten[i] = true;
                }
                hits.put(at, new Span(at, end, List.copyOf(byName.get(name))));
            }
        }
        return List.copyOf(hits.values());
    }

    /** 这一段是不是已经被更长的名字吃掉了。 */
    private static boolean chewed(boolean[] eaten, int from, int to) {
        for (int i = from; i < to; i++) {
            if (eaten[i]) {
                return true;
            }
        }
        return false;
    }

    /** 名字后面紧跟着字母或数字 = 没整个对上({@code @Ann} 遇上 {@code @Anna})。 */
    private static boolean glued(String text, int end) {
        return end < text.length() && Character.isLetterOrDigit(text.charAt(end));
    }
}
