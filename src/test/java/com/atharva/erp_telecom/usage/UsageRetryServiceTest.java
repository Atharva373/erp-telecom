package com.atharva.erp_telecom.usage;

import com.atharva.erp_telecom.mediation.MediatedUsageEntity;
import com.atharva.erp_telecom.mediation.MediatedUsageRepository;
import com.atharva.erp_telecom.mediation.MediationStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.LongStream;

import static com.atharva.erp_telecom.usage.UsageRetryService.PAGE_SIZE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class UsageRetryServiceTest {

    private final MediatedUsageRepository repository = mock(MediatedUsageRepository.class);
    private final UsagePipeline pipeline = mock(UsagePipeline.class);
    private final UsageRetryService service = new UsageRetryService(repository, pipeline);

    private void page(long afterId, long firstId, long lastId) {
        List<MediatedUsageEntity> rows = LongStream.rangeClosed(firstId, lastId).mapToObj(id -> {
            MediatedUsageEntity row = new MediatedUsageEntity();
            row.setId(id);
            row.setSourceSystem("SW1");
            row.setSourceEventId("e" + id);
            return row;
        }).toList();
        when(repository.findByStatusAndCreatedOnBeforeAndIdGreaterThanOrderById(
                eq(MediationStatus.RATED), any(), eq(afterId), any())).thenReturn(rows);
    }

    @Test
    void rowsThatKeepFailingDoNotBlockTheNextPage() {
        page(0, 1, PAGE_SIZE);
        page(PAGE_SIZE, PAGE_SIZE + 1, PAGE_SIZE + 3);
        when(pipeline.post(any())).thenAnswer(call -> {
            if (call.<MediatedUsageEntity>getArgument(0).getId() <= PAGE_SIZE) {
                throw new IllegalStateException("period closed");
            }
            return UsageOutcome.POSTED;
        });

        UsageRetryResult result = service.retryStuck();

        assertThat(result.found()).isEqualTo(PAGE_SIZE + 3);
        assertThat(result.posted()).isEqualTo(3);
        assertThat(result.failed()).isEqualTo(PAGE_SIZE);
        assertThat(result.failures()).hasSize(UsageRetryResult.MAX_FAILURES)
                .first().isEqualTo(new UsageRetryResult.Failure("SW1", "e1", "period closed"));
    }

    @Test
    void aFailedRunDoesNotKillTheScheduler() {
        UsageRetryService broken = mock(UsageRetryService.class);
        when(broken.retryStuck()).thenThrow(new IllegalStateException("database down"));
        assertThatCode(() -> new UsageRetryJob(broken).retryStuck()).doesNotThrowAnyException();
    }
}
