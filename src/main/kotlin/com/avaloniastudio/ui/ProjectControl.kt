package com.avaloniastudio.ui

import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable

internal data class ProjectControl(val namespace: String, val name: String) {
    val qualifiedName: String get() = if (namespace.isEmpty()) name else "$namespace.$name"

    companion object {
        val flavor = DataFlavor("application/x-avaloniastudio-project-control;class=java.lang.String")
        private val qualified = Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+")

        fun parse(value: String): ProjectControl? = value.takeIf(qualified::matches)?.let {
            ProjectControl(it.substringBeforeLast('.'), it.substringAfterLast('.'))
        }

        fun read(transfer: Transferable): ProjectControl? = runCatching {
            (transfer.getTransferData(flavor) as? String)?.let { value ->
                if (Regex("[A-Za-z_][A-Za-z0-9_]*").matches(value)) ProjectControl("", value) else parse(value)
            }
        }.getOrNull()
    }
}
