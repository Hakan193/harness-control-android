package io.harnesscontrol.app.core

/** Puts a public key into ~/.ssh/authorized_keys of a server, the way ssh-copy-id does, for "key by one tap". */
object AuthorizedKeys {
    // type, base64 blob, optional comment of harmless characters only: the line ends up inside a shell command
    private val LINE = Regex("""^(ecdsa-sha2-nistp256|ssh-ed25519|ssh-rsa) ([A-Za-z0-9+/]+=*)( [A-Za-z0-9_.@-]+)?$""")

    private fun quote(s: String) = "'" + s.replace("'", "'\\''") + "'"

    /**
     * Folder 700, file 600, a missing final newline repaired, nothing added if the key (compared without its comment) is already there.
     * Throws [IllegalArgumentException] for anything that does not look like one public key line.
     */
    fun command(publicLine: String): String {
        val m = LINE.matchEntire(publicLine) ?: throw IllegalArgumentException("not a public key line")
        val keyPart = "${m.groupValues[1]} ${m.groupValues[2]}"
        val f = "\"\$HOME/.ssh/authorized_keys\""
        return "umask 077; mkdir -p \"\$HOME/.ssh\" && chmod 700 \"\$HOME/.ssh\" && touch $f && chmod 600 $f" +
            " && { [ -z \"\$(tail -c1 $f)\" ] || echo >> $f; }" +
            " && { grep -qF -- ${quote(keyPart)} $f || printf '%s\\n' ${quote(publicLine)} >> $f; }"
    }
}
