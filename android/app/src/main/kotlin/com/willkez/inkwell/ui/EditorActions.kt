package com.willkez.inkwell.ui

/** Things the UI asks of the host activity (file pickers, system clipboard). */
interface EditorActions {
    fun save()
    fun saveCopy(format: String)
    fun openFile()
    fun pickPicture()
    fun copy(cut: Boolean)
    fun paste()
    /** Text on Android's system clipboard ("" when empty), for Keep Text Only / Merge Formatting / Paste Special. */
    fun clipboardText(): String
    fun close()
    /** Opens the save-location dialog (permanent folder, or ask every time). */
    fun chooseSaveFolder()
    /** Opens the app-theme dialog. */
    fun chooseTheme()
}
