package com.atharva.erp_telecom.rating;

import com.atharva.erp_telecom.usage.InvalidUsageEventException;
import com.atharva.erp_telecom.usage.UsageType;
import com.atharva.erp_telecom.usage.UsageUnit;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RatingServiceTest {

    private final RatingService rating = new RatingService();

    @Test
    void voiceSecondsTimesRate() {
        RatedUsage r = rating.rate(UsageType.VOICE, new BigDecimal("125"), UsageUnit.SECONDS, new BigDecimal("0.10"));
        assertThat(r.amount()).isEqualByComparingTo("12.50");
        assertThat(r.amount().scale()).isEqualTo(2);
    }

    @Test
    void minutesAreConvertedToSecondsBeforeRating() {
        RatedUsage r = rating.rate(UsageType.VOICE, new BigDecimal("2"), UsageUnit.MINUTES, new BigDecimal("0.10"));
        assertThat(r.ratedQuantity()).isEqualByComparingTo("120");
        assertThat(r.amount()).isEqualByComparingTo("12.00");
    }

    @Test
    void kilobytesConvertExactlyToMegabytes() {
        RatedUsage r = rating.rate(UsageType.DATA, new BigDecimal("512"), UsageUnit.KB, new BigDecimal("1.00"));
        assertThat(r.ratedQuantity()).isEqualByComparingTo("0.5");
        assertThat(r.amount()).isEqualByComparingTo("0.50");
    }

    @Test
    void roundsHalfUpOnceAtTheEnd() {
        // 3 x 0.005 = 0.015 -> 0.02. Rounding the rate first would give 3 x 0.01 = 0.03.
        RatedUsage r = rating.rate(UsageType.SMS, new BigDecimal("3"), UsageUnit.COUNT, new BigDecimal("0.005"));
        assertThat(r.amount()).isEqualByComparingTo("0.02");
    }

    @Test
    void missingRateIsNotRetryable() {
        assertThatThrownBy(() -> rating.rate(UsageType.SMS, BigDecimal.ONE, UsageUnit.COUNT, null))
                .isInstanceOf(InvalidUsageEventException.class);
    }

    @Test
    void unitMustMatchUsageType() {
        assertThatThrownBy(() -> rating.rate(UsageType.VOICE, BigDecimal.ONE, UsageUnit.MB, BigDecimal.ONE))
                .isInstanceOf(InvalidUsageEventException.class);
    }
}
