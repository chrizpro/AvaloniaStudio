package com.avaloniastudio.ui

import com.intellij.ide.CopyProvider
import com.intellij.ide.CutProvider
import com.intellij.ide.PasteProvider
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.DataSink
import com.intellij.openapi.actionSystem.PlatformDataKeys
import java.awt.Toolkit
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import javax.swing.AbstractAction
import javax.swing.JComponent
import javax.swing.JMenuItem
import javax.swing.JPopupMenu
import javax.swing.KeyStroke

/** Copy, cut and paste of designer controls through the IDE's clipboard actions and their shortcuts. */
internal class DesignerClipboard(
    private val canCopy: () -> Boolean,
    private val canPaste: () -> Boolean,
    private val copy: (cut: Boolean) -> Unit,
    private val paste: () -> Unit,
) : CopyProvider, CutProvider, PasteProvider {
    override fun getActionUpdateThread() = ActionUpdateThread.EDT
    override fun performCopy(dataContext: DataContext) = copy(false)
    override fun isCopyEnabled(dataContext: DataContext) = canCopy()
    override fun isCopyVisible(dataContext: DataContext) = true
    override fun performCut(dataContext: DataContext) = copy(true)
    override fun isCutEnabled(dataContext: DataContext) = canCopy()
    override fun isCutVisible(dataContext: DataContext) = true
    override fun performPaste(dataContext: DataContext) = paste()
    override fun isPastePossible(dataContext: DataContext) = canPaste()
    override fun isPasteEnabled(dataContext: DataContext) = canPaste()

    fun provide(sink: DataSink) {
        sink[PlatformDataKeys.COPY_PROVIDER] = this
        sink[PlatformDataKeys.CUT_PROVIDER] = this
        sink[PlatformDataKeys.PASTE_PROVIDER] = this
    }

    /** Swing fallback for when the IDE keymap does not route the shortcut to the providers. */
    fun installKeys(component: JComponent) {
        val menu = Toolkit.getDefaultToolkit().menuShortcutKeyMaskEx
        fun bind(key: Int, name: String, action: () -> Unit) {
            component.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key, menu), name)
            component.actionMap.put(name, object : AbstractAction() {
                override fun actionPerformed(event: ActionEvent) = action()
            })
        }
        bind(KeyEvent.VK_C, "avaloniaCopyControls") { if (canCopy()) copy(false) }
        bind(KeyEvent.VK_X, "avaloniaCutControls") { if (canCopy()) copy(true) }
        bind(KeyEvent.VK_V, "avaloniaPasteControls") { if (canPaste()) paste() }
    }

    fun addMenuItems(menu: JPopupMenu) {
        val mask = Toolkit.getDefaultToolkit().menuShortcutKeyMaskEx
        fun item(label: String, key: Int, enabled: Boolean, action: () -> Unit) = menu.add(JMenuItem(label).apply {
            accelerator = KeyStroke.getKeyStroke(key, mask)
            isEnabled = enabled
            addActionListener { action() }
        })
        val copyable = canCopy()
        item("Copy", KeyEvent.VK_C, copyable) { copy(false) }
        item("Cut", KeyEvent.VK_X, copyable) { copy(true) }
        item("Paste", KeyEvent.VK_V, canPaste()) { paste() }
    }
}
