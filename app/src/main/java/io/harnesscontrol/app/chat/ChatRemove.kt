package io.harnesscontrol.app.chat

/** True while the session is not over: the service lists it and has not reported it ended. */
fun isLive(inst: Instance?): Boolean = inst != null && inst.state != RunState.ENDED

/**
 * May this chat leave the list? Only if its session is over: reported ended, or ([listKnown]: online and a list of the service has arrived) not listed any more.
 * Not sure (offline, or the list has not arrived yet) counts as still running: removing never touches a session on the server, but the row must not vanish by mistake.
 */
fun removable(inst: Instance?, listKnown: Boolean): Boolean = if (inst == null) listKnown else inst.state == RunState.ENDED

/** One row of the list as far as removing goes. */
class RemoveRow(val key: String, val removable: Boolean)

/** [go]: the chosen chats that leave the list; [stay]: the chosen chats that are still running and stay. */
class RemovePlan(val go: List<String>, val stay: List<String>)

fun removePlan(selection: Set<String>, rows: List<RemoveRow>): RemovePlan = rows.filter { it.key in selection }.partition { it.removable }.let { (go, stay) -> RemovePlan(go.map { it.key }, stay.map { it.key }) }

/** The selection after a tap on [key]: it is chosen or not chosen anymore; null = nothing is left, the selection ends. */
fun selectionAfterTap(selection: Set<String>, key: String): Set<String>? = (if (key in selection) selection - key else selection + key).takeIf { it.isNotEmpty() }

/** The selection reduced to the rows that still exist (a chat can vanish meanwhile); null when nothing is left. */
fun selectionOf(selection: Set<String>, existing: Set<String>): Set<String>? = (selection intersect existing).takeIf { it.isNotEmpty() }

/** A removed chat stays out of the list while its session is over (the service may keep reporting it); a session that runs again shows up again. */
fun listed(live: Boolean, key: String, removed: Set<String>): Boolean = live || key !in removed

/** The marks that are forgotten: the sessions that run again (when they end, they are a new chat). */
fun marksToDrop(removed: Set<String>, live: Set<String>): Set<String> = removed intersect live

fun afterRemove(removed: Set<String>, go: Collection<String>): Set<String> = removed + go

/** Undo gives back exactly [go]; what was removed earlier stays removed. */
fun afterUndo(removed: Set<String>, go: Collection<String>): Set<String> = removed - go.toSet()

/** Pinning the selection: if all are pinned already they are all unpinned, else all are pinned. */
fun pinnedAfter(pinned: Set<String>, selection: Set<String>): Set<String> = if (pinned.containsAll(selection)) pinned - selection else pinned + selection

/** A row swiped to the left stays open when it was pulled past the middle of the red area ([actionPx] wide); [offsetPx] is negative to the left. */
fun swipeRevealed(offsetPx: Float, actionPx: Float): Boolean = -offsetPx > actionPx / 2
