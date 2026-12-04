package com.orbit.server.domain.campaign.domain.change;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CampaignChangeTest {

    private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");

    @Test
    @DisplayName("#191: 수동 변경은 판정 수치 없이 만든다")
    void createsManualChangeWithoutVerdict() {
        CampaignChange change = CampaignChange.manual(CampaignChangeAction.PROMOTED, NOW);

        assertThat(change.trigger()).isEqualTo(CampaignChangeTrigger.MANUAL);
        assertThat(change.verdict()).isNull();
    }

    @Test
    @DisplayName("#191: 수동 변경에 판정 수치를 남기면 거부한다")
    void rejectsManualChangeWithVerdict() {
        assertThatThrownBy(() -> new CampaignChange(
                        CampaignChangeAction.PROMOTED, CampaignChangeTrigger.MANUAL, NOW, new RolloutVerdict(1, 0)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("#191: 자동 변경에 판정 수치가 없으면 거부한다")
    void rejectsAutoChangeWithoutVerdict() {
        assertThatThrownBy(() -> new CampaignChange(CampaignChangeAction.PAUSED, CampaignChangeTrigger.AUTO, NOW, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("#191: 판정 수치는 음수일 수 없다")
    void rejectsNegativeVerdictCount() {
        assertThatThrownBy(() -> new RolloutVerdict(-1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RolloutVerdict(0, -1)).isInstanceOf(IllegalArgumentException.class);
    }
}
