package io.harnesscontrol.app.core

import io.harnesscontrol.app.keys.TextStore

/** 0.9.2: a switch for one extra function: key, German title, on from the factory. Every branch brings its own list (FunktionSchalterA/B/C); the page "Funktionen" shows them all. */
typealias Funktion = Triple<String, String, Boolean>

object Funktionen {
    /** All lists of the page, in the order shown: motion and feel (B), chat view (A), activity, list, cost (C). */
    val alle: List<Funktion> get() = FunktionSchalterB.alle + FunktionSchalterA.alle + FunktionSchalterC.alle

    fun an(store: TextStore, liste: List<Funktion>, schluessel: String): Boolean =
        store.get("fn_$schluessel")?.let { it == "1" } ?: liste.firstOrNull { it.first == schluessel }?.third ?: true

    fun setze(store: TextStore, schluessel: String, an: Boolean) = store.put("fn_$schluessel", if (an) "1" else "0")
}
