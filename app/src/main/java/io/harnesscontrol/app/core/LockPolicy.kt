package io.harnesscontrol.app.core

/** [lockApp] is the starting value of the app lock; [ask]: the question "switch the app lock on?" is due. */
class LockDefault(val lockApp: Boolean, val ask: Boolean)

/** How the cover can be opened on this phone. */
enum class CoverWay { READY, ALLOW_SCREEN_LOCK, NO_METHOD }

object LockPolicy {
    /**
     * [stored]: what was saved (null: never); [existingInstall]: the app was in use before the lock became "on" from the factory; [asked]: the question was answered.
     * On from the factory on a new install; an old install is never switched on quietly: it is asked once.
     */
    fun initial(stored: Boolean?, existingInstall: Boolean, asked: Boolean): LockDefault = when {
        stored == true -> LockDefault(true, false)
        existingInstall -> LockDefault(false, !asked)
        stored == false -> LockDefault(false, false)
        else -> LockDefault(true, false)
    }

    /** A cover that cannot be opened again is a lock-out: with [CoverWay.NO_METHOD] it must not close; with [CoverWay.ALLOW_SCREEN_LOCK] the screen lock is allowed first. */
    fun coverWay(biometric: Boolean, credentialAllowed: Boolean, credentialAvailable: Boolean): CoverWay =
        if (biometric || (credentialAllowed && credentialAvailable)) CoverWay.READY else if (credentialAvailable) CoverWay.ALLOW_SCREEN_LOCK else CoverWay.NO_METHOD
}
