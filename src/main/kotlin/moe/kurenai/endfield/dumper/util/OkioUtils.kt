package moe.kurenai.endfield.dumper.util

import okio.FileSystem
import okio.Path

object OkioUtils {
    val FS = FileSystem.SYSTEM

    fun Path.exists(): Boolean = FS.exists(this)
}