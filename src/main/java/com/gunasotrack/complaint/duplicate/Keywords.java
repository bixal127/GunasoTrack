package com.gunasotrack.complaint.duplicate;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The words of a title that matter for spotting the same problem twice (brief §9: "simple keyword matching is
 * enough"). Plain Java, unit-tested.
 * <ul>
 *   <li>lower case, split on anything that isn't a letter or digit (Devanagari works too: its vowel signs count
 *       as part of the word);</li>
 *   <li>words of 3 or more characters that aren't common filler ("the", "near", "since"...);</li>
 *   <li>a plain English plural is made singular ("pipes" → "pipe"), so the two still match.</li>
 * </ul>
 */
public final class Keywords {

    private static final Set<String> FILLER = Set.of(
            "the", "and", "for", "with", "near", "from", "not", "has", "have", "had", "been", "this", "that", "our",
            "are", "was", "were", "very", "since", "there", "into", "out", "all", "any", "too", "its", "days",
            "day", "week", "weeks", "today", "yesterday", "still", "again", "please", "problem", "issue");

    private Keywords() {
    }

    public static Set<String> of(String text) {
        Set<String> words = new LinkedHashSet<>();
        if (text == null) {
            return words;
        }
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{M}\\p{N}]+")) {
            if (word.length() >= 3 && !FILLER.contains(word)) {
                words.add(singular(word));
            }
        }
        return words;
    }

    /** How many keywords two titles share. */
    public static int shared(Set<String> a, Set<String> b) {
        return (int) a.stream().filter(b::contains).count();
    }

    private static String singular(String word) {
        boolean plural = word.length() > 4 && word.endsWith("s") && !word.endsWith("ss");
        return plural ? word.substring(0, word.length() - 1) : word;
    }
}
