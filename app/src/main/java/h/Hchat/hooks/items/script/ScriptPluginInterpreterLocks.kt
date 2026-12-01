package h.Hchat.hooks.items.script

import bsh.Interpreter
import java.util.WeakHashMap
import java.util.concurrent.locks.ReentrantLock

/** 插件解释器串行锁。 */
internal object ScriptPluginInterpreterLocks {
    private val locks = WeakHashMap<Interpreter, ReentrantLock>()

    fun lockFor(interpreter: Interpreter): ReentrantLock {
        return synchronized(locks) {
            locks.getOrPut(interpreter) { ReentrantLock() }
        }
    }

    inline fun <T> withInterpreterLock(interpreter: Interpreter, block: () -> T): T {
        val lock = lockFor(interpreter)
        lock.lock()
        return try {
            block()
        } finally {
            lock.unlock()
        }
    }

    fun callLifecycle(interpreter: Interpreter, name: String) {
        runCatching {
            withInterpreterLock(interpreter) {
                interpreter.eval("$name();")
            }
        }.onFailure {
            val message = it.message.orEmpty()
            if (!message.contains("Command not found", ignoreCase = true)
                && !message.contains("undefined", ignoreCase = true)
                && !message.contains("not found", ignoreCase = true)
            ) {
                throw it
            }
        }
    }
}
