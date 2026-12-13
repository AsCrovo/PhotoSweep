package com.cleansweep.domain.task

import com.cleansweep.data.db.entity.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plan A-1: the "false completed" task.
 *
 * The bug: reaching the end of the queue with a full apply sheet marked the task `COMPLETED`, because
 * the swiper counted the photos in its *pending* batch as processed. The photos had not been touched,
 * the user never confirmed, and a process kill then dropped the batch for good. These tests pin both
 * halves of the fix: the counter only counts final decisions, and `COMPLETED` needs the queue empty
 * **and** nothing pending.
 */
class TaskCompletionPolicyTest {

    // ----- counting -----

    @Test
    fun `processed counts final decisions only`() {
        val decisions = listOf("KEEP", "DELETE", "MOVE", "SKIP", "PENDING")
        assertEquals(3, TaskCompletionPolicy.countProcessed(decisions))
    }

    @Test
    fun `processed never counts a queued swipe`() {
        // The exact regression: 5 swiped photos that were never applied are not 5 processed photos.
        val decisions = List(5) { "PENDING_DELETE" } + List(5) { "PENDING_MOVE" }
        assertEquals(0, TaskCompletionPolicy.countProcessed(decisions))
    }

    @Test
    fun `pending counts the queued swipes only`() {
        val decisions = listOf(
            "PENDING_DELETE", "PENDING_DELETE", "PENDING_MOVE",
            "KEEP", "DELETE", "MOVE", "SKIP", "PENDING"
        )
        assertEquals(3, TaskCompletionPolicy.countPending(decisions))
        assertEquals(3, TaskCompletionPolicy.countProcessed(decisions))
    }

    @Test
    fun `an empty state table reports zero of both`() {
        assertEquals(0, TaskCompletionPolicy.countProcessed(emptyList()))
        assertEquals(0, TaskCompletionPolicy.countPending(emptyList()))
    }

    // ----- status -----

    @Test
    fun `an unfinished queue with nothing pending is active`() {
        val status = TaskCompletionPolicy.resolveStatus(
            isQueueExhausted = false,
            pendingChangeCount = 0,
            storedPendingCount = 0,
            processed = 12,
            total = 40
        )
        assertEquals(TaskStatus.ACTIVE, status)
    }

    @Test
    fun `an exhausted queue with nothing pending is completed`() {
        val status = TaskCompletionPolicy.resolveStatus(
            isQueueExhausted = true,
            pendingChangeCount = 0,
            storedPendingCount = 0,
            processed = 40,
            total = 40
        )
        assertEquals(TaskStatus.COMPLETED, status)
    }

    @Test
    fun `an exhausted queue with an unapplied batch stays active`() {
        // The user swiped the last photo and the summary sheet opened: the work is queued, not done.
        val status = TaskCompletionPolicy.resolveStatus(
            isQueueExhausted = true,
            pendingChangeCount = 7,
            storedPendingCount = 7,
            processed = 33,
            total = 40
        )
        assertEquals(TaskStatus.ACTIVE, status)
    }

    @Test
    fun `a database row still pending keeps the task active`() {
        // The in-memory batch was lost (process killed) but the rows survived; recovery will rebuild
        // it, so the task must not claim completion in the meantime.
        val status = TaskCompletionPolicy.resolveStatus(
            isQueueExhausted = true,
            pendingChangeCount = 0,
            storedPendingCount = 3,
            processed = 37,
            total = 40
        )
        assertEquals(TaskStatus.ACTIVE, status)
    }

    @Test
    fun `an explicit completion request is still vetoed by pending work`() {
        // `persistTaskProgress(completed = true)` used to be an unconditional COMPLETED. It must not
        // be able to overrule the fact that the user has not confirmed anything.
        val status = TaskCompletionPolicy.resolveStatus(
            isQueueExhausted = true,
            pendingChangeCount = 4,
            storedPendingCount = 0,
            processed = 36,
            total = 40,
            forceCompleted = true
        )
        assertEquals(TaskStatus.ACTIVE, status)
    }

    @Test
    fun `a full counter with nothing pending completes the task`() {
        val status = TaskCompletionPolicy.resolveStatus(
            isQueueExhausted = false,
            pendingChangeCount = 0,
            storedPendingCount = 0,
            processed = 40,
            total = 40
        )
        assertEquals(TaskStatus.COMPLETED, status)
    }

    @Test
    fun `an empty album never completes a task`() {
        val status = TaskCompletionPolicy.resolveStatus(
            isQueueExhausted = true,
            pendingChangeCount = 0,
            storedPendingCount = 0,
            processed = 0,
            total = 0
        )
        assertEquals(TaskStatus.ACTIVE, status)
    }

    // ----- the reported counter -----

    @Test
    fun `an active task reports the honest count`() {
        assertEquals(
            12,
            TaskCompletionPolicy.reportedProcessed(processed = 12, total = 40, status = TaskStatus.ACTIVE)
        )
    }

    @Test
    fun `a completed task reports a full bar`() {
        // Photos organized before the task existed have no state row, so the honest count can be
        // lower than the total; a finished bar should still look finished.
        assertEquals(
            40,
            TaskCompletionPolicy.reportedProcessed(processed = 30, total = 40, status = TaskStatus.COMPLETED)
        )
    }

    @Test
    fun `the reported count is clamped to the total`() {
        assertEquals(
            10,
            TaskCompletionPolicy.reportedProcessed(processed = 99, total = 10, status = TaskStatus.ACTIVE)
        )
    }

    @Test
    fun `a negative count is reported as zero`() {
        assertEquals(
            0,
            TaskCompletionPolicy.reportedProcessed(processed = -5, total = 10, status = TaskStatus.ACTIVE)
        )
    }

    // ----- reconciling a *stored* status in the to-do list -----

    @Test
    fun `a stored COMPLETED with unapplied rows is demoted to ACTIVE`() {
        // The 1.2.0 "false completed": the swipe was counted as done while the file was untouched.
        assertEquals(
            TaskStatus.ACTIVE,
            TaskCompletionPolicy.reconcileStoredStatus(
                storedStatus = TaskStatus.COMPLETED,
                pendingCount = 4,
                processed = 36,
                total = 40
            )
        )
    }

    @Test
    fun `an archived task is never demoted`() {
        // Archiving is the user's own choice, not a progress fact.
        assertEquals(
            TaskStatus.ARCHIVED,
            TaskCompletionPolicy.reconcileStoredStatus(
                storedStatus = TaskStatus.ARCHIVED,
                pendingCount = 3,
                processed = 10,
                total = 40
            )
        )
    }

    @Test
    fun `a genuinely finished task is not demoted by an empty album`() {
        // The album was emptied by another app: `total == 0` proves nothing either way.
        assertEquals(
            TaskStatus.COMPLETED,
            TaskCompletionPolicy.reconcileStoredStatus(
                storedStatus = TaskStatus.COMPLETED,
                pendingCount = 0,
                processed = 0,
                total = 0
            )
        )
    }

    @Test
    fun `a task with photos organized before it existed is not demoted`() {
        // 30 were organized before the task was created and have no state row, so 10 < 40 understates
        // a genuinely finished task; the stored status has to survive.
        assertEquals(
            TaskStatus.COMPLETED,
            TaskCompletionPolicy.reconcileStoredStatus(
                storedStatus = TaskStatus.COMPLETED,
                pendingCount = 0,
                processed = 10,
                total = 40
            )
        )
    }

    @Test
    fun `a stored ACTIVE with a full count is promoted`() {
        assertEquals(
            TaskStatus.COMPLETED,
            TaskCompletionPolicy.reconcileStoredStatus(
                storedStatus = TaskStatus.ACTIVE,
                pendingCount = 0,
                processed = 40,
                total = 40
            )
        )
    }

    @Test
    fun `a stored ACTIVE that still has work stays ACTIVE`() {
        assertEquals(
            TaskStatus.ACTIVE,
            TaskCompletionPolicy.reconcileStoredStatus(
                storedStatus = TaskStatus.ACTIVE,
                pendingCount = 0,
                processed = 12,
                total = 40
            )
        )
    }

    @Test
    fun `pending work is the only conclusive demotion`() {
        // Everything else is ambiguous, so the stored value is kept.
        assertEquals(
            TaskStatus.ACTIVE,
            TaskCompletionPolicy.reconcileStoredStatus(
                storedStatus = TaskStatus.ACTIVE,
                pendingCount = 1,
                processed = 39,
                total = 40
            )
        )
    }
}
