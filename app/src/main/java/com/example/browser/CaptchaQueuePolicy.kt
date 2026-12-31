package com.example.browser

/**
 * Pure FIFO queue policy governing which isolated browser tab is currently hoisted
 * into the full-size interactive CAPTCHA Focus Stage.
 */
object CaptchaQueuePolicy {

    data class QueueUpdate(
        val queue: List<String>,
        val focusedTabId: String?,
        val promotedTabId: String? = null,
        val autoUnminimized: Boolean = false,
    )

    /**
     * Enqueues [tabId].
     * - If [tabId] is genuinely new and [isMinimized] is true, auto-unminimizes the stage
     *   so new CAPTCHA challenges are never missed.
     * - If [isPriority] is true (reopened after signature error, expiry, or accidental close),
     *   inserts [tabId] right after the currently focused tab (or at index 0 if idle) so it
     *   never interrupts an in-progress drag yet still jumps ahead of fresh background tabs.
     */
    fun enqueue(
        currentQueue: List<String>,
        currentFocusedId: String?,
        tabId: String,
        isMinimized: Boolean,
        isPriority: Boolean = false,
        allowAutoPopup: Boolean = true,
    ): QueueUpdate {
        val wasQueued = currentQueue.contains(tabId)
        val nextQueue = when {
            wasQueued -> currentQueue
            isPriority -> {
                val mutable = currentQueue.toMutableList()
                val insertAt = if (currentFocusedId != null) {
                    val focusedIdx = mutable.indexOf(currentFocusedId)
                    if (focusedIdx >= 0) focusedIdx + 1 else 0
                } else {
                    0
                }
                mutable.add(insertAt.coerceIn(0, mutable.size), tabId)
                mutable.toList()
            }
            else -> currentQueue + tabId
        }
        val shouldAutoUnminimize = allowAutoPopup && isMinimized && !wasQueued
        val effectiveMinimized = if (shouldAutoUnminimize) false else isMinimized
        val shouldPromote = allowAutoPopup && currentFocusedId == null && !effectiveMinimized
        val nextFocused = when {
            shouldAutoUnminimize -> tabId
            shouldPromote -> nextQueue.firstOrNull()
            else -> currentFocusedId
        }
        val promoted = if (nextFocused != null && nextFocused != currentFocusedId) {
            nextFocused
        } else {
            null
        }
        return QueueUpdate(
            queue = nextQueue,
            focusedTabId = nextFocused,
            promotedTabId = promoted,
            autoUnminimized = shouldAutoUnminimize,
        )
    }

    fun dequeue(
        currentQueue: List<String>,
        currentFocusedId: String?,
        tabId: String,
        isMinimized: Boolean,
    ): QueueUpdate {
        if (!currentQueue.contains(tabId) && currentFocusedId != tabId) {
            return QueueUpdate(currentQueue, currentFocusedId)
        }
        val nextQueue = currentQueue.filterNot { it == tabId }
        val wasFocused = currentFocusedId == tabId
        val nextFocused = when {
            !wasFocused -> currentFocusedId
            isMinimized -> null
            else -> nextQueue.firstOrNull()
        }
        return QueueUpdate(
            queue = nextQueue,
            focusedTabId = nextFocused,
            promotedTabId = if (wasFocused && nextFocused != null) nextFocused else null,
        )
    }

    fun deferToBack(
        currentQueue: List<String>,
        currentFocusedId: String?,
        tabId: String,
    ): QueueUpdate {
        if (currentQueue.size <= 1 || !currentQueue.contains(tabId)) {
            return QueueUpdate(currentQueue, currentFocusedId)
        }
        val nextQueue = currentQueue.filterNot { it == tabId } + tabId
        val nextFocused = nextQueue.firstOrNull()
        return QueueUpdate(
            queue = nextQueue,
            focusedTabId = nextFocused,
            promotedTabId = if (nextFocused != currentFocusedId) nextFocused else null,
        )
    }

    fun focusSpecific(
        currentQueue: List<String>,
        tabId: String,
    ): QueueUpdate {
        val nextQueue = if (currentQueue.contains(tabId)) currentQueue else currentQueue + tabId
        return QueueUpdate(
            queue = nextQueue,
            focusedTabId = tabId,
            promotedTabId = tabId,
        )
    }
}
