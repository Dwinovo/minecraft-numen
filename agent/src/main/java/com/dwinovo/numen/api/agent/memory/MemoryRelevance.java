package com.dwinovo.numen.api.agent.memory;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/** 只比较本地的索引文本。中文用相邻汉字，其他语言用词；同分时保留原来从新到旧的顺序。 */
public final class MemoryRelevance {
    private MemoryRelevance() {}

    private record Match<T>(T row, int score) {}

    public static <T> List<T> rank(String question, List<T> rows, Function<T, String> name,
                                    Function<T, String> description) {
        String q = normalize(question, 512);
        var words = terms(q);
        if (words.isEmpty()) return List.of();
        return rows.stream().map(row -> new Match<>(row,
                        score(q, words, normalize(name.apply(row), 128), normalize(description.apply(row), 512))))
                .filter(hit -> hit.score() > 0)
                .sorted(Comparator.comparingInt(Match<T>::score).reversed())
                .limit(4).map(Match::row).toList();
    }

    private static int score(String query, Set<String> words, String name, String description) {
        int score = name.length() >= 2 && query.contains(name) ? 1000 : 0;
        if (query.length() >= 2 && description.contains(query)) score += 300;
        var names = terms(name);
        var details = terms(description);
        for (String part : words) {
            if (names.contains(part)) score += 8;
            if (details.contains(part)) score += 3;
        }
        return score;
    }

    private static String normalize(String s, int limit) {
        if (s == null) return "";
        return Normalizer.normalize(s.substring(0, Math.min(s.length(), limit)), Normalizer.Form.NFKC)
                .strip().toLowerCase(Locale.ROOT);
    }

    private static Set<String> terms(String s) {
        Set<String> terms = new LinkedHashSet<>();
        StringBuilder word = new StringBuilder();
        int previous = -1;
        for (int i = 0; i <= s.length() && terms.size() < 96; ) {
            int cp = i == s.length() ? 0 : s.codePointAt(i);
            i += Character.charCount(cp);
            boolean han = Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN;
            if (!han && Character.isLetterOrDigit(cp)) {
                word.appendCodePoint(cp);
            } else {
                if (word.length() >= 2) terms.add(word.toString());
                word.setLength(0);
            }
            if (han && previous != -1) {
                terms.add(new StringBuilder().appendCodePoint(previous).appendCodePoint(cp).toString());
            }
            previous = han ? cp : -1;
        }
        return terms;
    }
}
