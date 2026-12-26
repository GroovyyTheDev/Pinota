package dev.pinota.reward;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RewardTest {

    @Test
    void chancesAreWrittenSoTheyCanBeRead() {
        assertEquals("", Reward.percent(100));
        assertEquals("25% ", Reward.percent(25));
        assertEquals("12.5% ", Reward.percent(12.5));
        assertEquals("0.0005% ", Reward.percent(0.0005));
    }
}
