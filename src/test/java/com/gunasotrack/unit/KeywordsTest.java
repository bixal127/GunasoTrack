package com.gunasotrack.unit;

import com.gunasotrack.complaint.duplicate.Keywords;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** The keyword rules behind "Already reported?" (brief §9). */
class KeywordsTest {

    @Test
    void keepsTheWordsThatMatter() {
        assertThat(Keywords.of("Pipe burst near the school gate!")).containsExactly("pipe", "burst", "school", "gate");
    }

    @Test
    void ignoresCaseShortWordsAndFiller() {
        assertThat(Keywords.of("NO water in WARD 5 since 3 days, please")).containsExactly("water", "ward");
    }

    @Test
    void aPluralMatchesTheSingular() {
        assertThat(Keywords.of("Street lights broken")).contains("light");
        assertThat(Keywords.of("Glass on the road")).contains("glass");   // a double s is not a plural
        assertThat(Keywords.of("Bus stop")).contains("bus");
    }

    @Test
    void worksForNepaliToo() {
        // "धारा" (tap) keeps its vowel signs as part of the word.
        assertThat(Keywords.of("धारा बिग्रियो, पानी आएन")).contains("धारा", "बिग्रियो", "पानी", "आएन");
    }

    @Test
    void sharedCountsCommonKeywords() {
        assertThat(Keywords.shared(Keywords.of("Water pipe burst at school"),
                Keywords.of("Burst pipes near the school gate"))).isEqualTo(3);
        assertThat(Keywords.shared(Keywords.of("Street light out"), Keywords.of("Garbage not collected"))).isZero();
    }

    @Test
    void nothingGivesNothing() {
        assertThat(Keywords.of(null)).isEmpty();
        assertThat(Keywords.of("  ... !!")).isEmpty();
    }
}
