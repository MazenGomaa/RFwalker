package com.rfwalker.core.source

/**
 * Runs [onFirstOwner] when the first owner arrives and [onLastOwner] when the last one leaves.
 * Idempotent per owner: starting twice with the same owner counts once, and stopping an owner that
 * does not hold the source is a harmless no-op (returns false).
 */
class RefCountedStarter(
    private val onFirstOwner: () -> Unit,
    private val onLastOwner: () -> Unit,
) {
    private val owners = LinkedHashSet<SourceOwner>()
    private val lock = Any()

    val ownerCount: Int get() = synchronized(lock) { owners.size }
    val isRunning: Boolean get() = ownerCount > 0
    fun owners(): Set<SourceOwner> = synchronized(lock) { owners.toSet() }

    /** @return true if this call added a new owner. */
    fun start(owner: SourceOwner): Boolean = synchronized(lock) {
        if (!owners.add(owner)) return false
        if (owners.size == 1) onFirstOwner()
        true
    }

    /** @return true if this call removed an owner. */
    fun stop(owner: SourceOwner): Boolean = synchronized(lock) {
        if (!owners.remove(owner)) return false
        if (owners.isEmpty()) onLastOwner()
        true
    }
}
