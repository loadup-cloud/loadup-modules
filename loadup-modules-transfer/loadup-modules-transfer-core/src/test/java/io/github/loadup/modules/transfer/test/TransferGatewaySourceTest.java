/*
 * Copyright (C) 2025-2026 LoadUp Cloud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.loadup.modules.transfer.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.loadup.commons.error.CommonException;
import io.github.loadup.modules.transfer.domain.gateway.TransferGateway;
import io.github.loadup.modules.transfer.domain.model.TransferStatus;
import io.github.loadup.modules.transfer.infrastructure.repository.TransferGatewayImpl;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class TransferGatewaySourceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final TransferGatewayImpl gateway = new TransferGatewayImpl(jdbc, () -> "id", Clock.systemDefaultZone());
    private final TransferGateway.Execution execution =
            new TransferGateway.Execution("task", "queue", 3, 4, TransferStatus.RUNNING, null);

    @Test
    void preservesCandidateOrderAndRejectsInvalidBatchSizes() {
        when(jdbc.query(any(String.class), any(RowMapper.class), any(Integer.class)))
                .thenReturn(List.of("first", "second"));
        assertThat(gateway.waitingSources(2)).containsExactly("first", "second");
        clearInvocations(jdbc);
        for (int limit : new int[] {0, -1, 101}) {
            assertThatThrownBy(() -> gateway.waitingSources(limit)).isInstanceOf(CommonException.class);
        }
    }

    @Test
    void staleExecutionIdentityIsRejectedByRunningWrites() {
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> gateway.progress(execution, 1, 2)).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> gateway.checkpoint(execution, "next")).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> gateway.succeed(execution, "file")).isInstanceOf(CommonException.class);
        assertThatThrownBy(() -> gateway.fail(execution, "failed")).isInstanceOf(CommonException.class);
    }

    @Test
    void runningWritesGuardQueueGenerationEpochAndState() {
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        gateway.progress(execution, 1, 2);
        var sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).update(sql.capture(), any(Object[].class));
        assertThat(sql.getValue())
                .contains("queue_task_id = ?", "execution_generation = ?", "execution_epoch = ?", "status = 'RUNNING'");
    }

    @Test
    void reviewMatchesMissingQueueIdByNullPredicateAndExactStatus() {
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        var lost = new TransferGateway.Execution("task", null, 3, 4, TransferStatus.QUEUED, null);
        gateway.review(lost, "Queue unavailable");
        var sql = ArgumentCaptor.forClass(String.class);
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(sql.capture(), args.capture());
        assertThat(sql.getValue())
                .contains(
                        "queue_task_id IS NULL",
                        "status = ?",
                        "status IN ('QUEUED','RUNNING')",
                        "execution_generation = ?",
                        "execution_epoch = ?")
                .doesNotContain("? IS NULL");
        assertThat(args.getValue()).contains(3L, 4L, "QUEUED");
    }

    @Test
    void reviewBindsNonNullQueueIdWithEqualityPredicate() {
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(1);
        gateway.review(execution, "Queue unavailable");
        var sql = ArgumentCaptor.forClass(String.class);
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(sql.capture(), args.capture());
        assertThat(sql.getValue()).contains("queue_task_id = ?", "status = ?", "status IN ('QUEUED','RUNNING')");
        assertThat(args.getValue()).contains(3L, 4L, "RUNNING", "queue");
    }

    @Test
    void reviewThrowsWhenNoRowChanges() {
        when(jdbc.update(anyString(), any(Object[].class))).thenReturn(0);
        assertThatThrownBy(() -> gateway.review(execution, "Queue unavailable")).isInstanceOf(CommonException.class);
        var lost = new TransferGateway.Execution("task", null, 3, 4, TransferStatus.QUEUED, null);
        assertThatThrownBy(() -> gateway.review(lost, "Queue unavailable")).isInstanceOf(CommonException.class);
    }
}
