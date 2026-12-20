package io.github.aoguai.sesameag.storage

import android.content.Context
import io.github.aoguai.sesameag.data.General
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException

object PrivateStorage {
    data class State(
        val ready: Boolean = false,
        val busy: Boolean = false,
        val message: String = "正在初始化私有存储"
    )
    private val mutableState = MutableStateFlow(State())
    val state = mutableState.asStateFlow()
    private lateinit var appContext: Context
    val isReady: Boolean get() = mutableState.value.ready
    val root: File get() = File(appContext.noBackupFilesDir, "store")
    internal val context: Context get() = appContext

    @Synchronized fun initialize(context: Context) {
        check(context.packageName == General.MODULE_PACKAGE_NAME)
        appContext = context.applicationContext
        try {
            val restoreCleaned = StoreAccess.recoverSnapshot(appContext)
            if (File(root, ".store-ready").isFile) {
                update(State(
                    ready = true,
                    message = if (restoreCleaned) "配置已保存到应用私有目录" else "配置可用，旧恢复副本待下次启动清理"
                ))
                return
            }

            check(!root.exists()) { "私有目录未完成提交，已保留原数据" }
            val empty = File(appContext.noBackupFilesDir, "store-initializing")
            check(!empty.exists() || empty.deleteRecursively()) { "无法清理初始化暂存目录" }
            check(File(empty, "config").mkdirs()) { "无法创建配置目录" }
            check(File(empty, "log").mkdirs()) { "无法创建日志目录" }
            StoreAccess.installSnapshot(empty)
        } catch (failure: Exception) {
            update(State(message = "私有存储初始化失败：${failure.message ?: failure.javaClass.simpleName}"))
        }
    }

    fun requireReady() { if (!isReady) throw IOException(mutableState.value.message) }
    internal fun update(state: State) { mutableState.value = state }

    fun clearContents(): List<String> = StoreAccess.transaction {
        val failures = mutableListOf<String>()
        // 清除业务数据时保留私有目录的提交标记。
        val children = root.listFiles() ?: throw IOException("无法读取私有目录")
        children.filter { it.name != ".store-ready" }.forEach {
            if (!it.deleteRecursively()) failures.add(it.path)
        }
        StoreAccess.syncDirectory(root)
        failures
    }
}
