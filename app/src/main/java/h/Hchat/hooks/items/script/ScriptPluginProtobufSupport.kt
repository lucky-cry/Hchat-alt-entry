package h.Hchat.hooks.items.script

import h.Hchat.hooks.items.protobuf.ProtobufPacketRuntime
import java.util.concurrent.atomic.AtomicBoolean
import java.util.function.Consumer

/** 脚本插件 protobuf 数据包监听注册。 */
internal object ScriptPluginProtobufSupport {
    private const val TAG = "[Hchat:Script]"
    private val lock = Any()
    private val registered = AtomicBoolean(false)
    private var dispatcher: ((ProtobufPacketRuntime.Packet) -> Unit)? = null
    private val listener = ProtobufPacketRuntime.Listener { packet ->
        dispatcher?.invoke(packet)
    }

    fun update(required: Boolean, dispatch: (ProtobufPacketRuntime.Packet) -> Unit) {
        dispatcher = dispatch
        synchronized(lock) {
            if (required) {
                if (!registered.compareAndSet(false, true)) return
                runCatching {
                    ProtobufPacketRuntime.registerListener(listener)
                }.onFailure {
                    registered.set(false)
                    h.Hchat.utils.HLog.e("$TAG 注册数据包监听器失败: ${it.message}", it)
                }
                return
            }
            if (!registered.compareAndSet(true, false)) return
            runCatching {
                ProtobufPacketRuntime.unregisterListener(listener)
            }.onFailure {
                registered.set(true)
                h.Hchat.utils.HLog.e("$TAG 注销数据包监听器失败: ${it.message}", it)
            }
        }
    }

    fun deliver(callback: Consumer<ScriptPluginRuntime.SendResult>?, success: Boolean, message: String?) {
        if (callback == null) return
        runCatching {
            callback.accept(ScriptPluginRuntime.SendResult(success, message.orEmpty()))
        }.onFailure {
            h.Hchat.utils.HLog.e("$TAG 数据包发送结果回调失败: ${it.message}", it)
        }
    }
}
