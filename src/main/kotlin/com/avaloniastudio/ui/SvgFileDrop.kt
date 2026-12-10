package com.avaloniastudio.ui

import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.io.File

internal fun svgDropFile(transfer: Transferable): File? = runCatching {
    val files = transfer.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
    (files?.singleOrNull() as? File)?.takeIf { it.isFile && it.extension.equals("svg", true) }
}.getOrNull()
