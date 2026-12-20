package id.mola.galery.data

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.providers.NNAPIFlags
import android.content.Context
import org.tensorflow.lite.Delegate
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.nio.ByteBuffer
import java.util.EnumSet

enum class ComputeBackend(val key: String, val label: String) {
    GPU("gpu", "GPU"),
    CPU("cpu", "CPU"),
    NPU("npu", "NPU"),
    HETEROGENEOUS("heterogeneous", "Heterogeneous");

    companion object {
        fun fromKey(key: String?): ComputeBackend =
            entries.firstOrNull { it.key == key } ?: HETEROGENEOUS
    }
}

class TfliteModel(
    val interpreter: Interpreter,
    private val delegates: List<Delegate>
) {
    fun close() {
        runCatching { interpreter.close() }
        delegates.forEach { delegate ->
            when (delegate) {
                is GpuDelegate -> runCatching { delegate.close() }
                is NnApiDelegate -> runCatching { delegate.close() }
            }
        }
    }
}

private fun gpuDelegate(): GpuDelegate? {
    val compat = CompatibilityList()
    if (!compat.isDelegateSupportedOnThisDevice) return null
    return GpuDelegate(
        compat.bestOptionsForThisDevice
            .setPrecisionLossAllowed(true)
            .setInferencePreference(
                org.tensorflow.lite.gpu.GpuDelegateFactory.Options
                    .INFERENCE_PREFERENCE_SUSTAINED_SPEED
            )
    )
}

private fun npuDelegate(): NnApiDelegate = NnApiDelegate(
    NnApiDelegate.Options()
        .setExecutionPreference(NnApiDelegate.Options.EXECUTION_PREFERENCE_SUSTAINED_SPEED)
        .setUseNnapiCpu(false)
        .setAllowFp16(true)
)

fun maxAiThreads(requested: Int): Int =
    maxOf(requested, Runtime.getRuntime().availableProcessors()).coerceIn(4, 8)

fun createTfliteModel(
    context: Context,
    pack: OptionalModelPack,
    model: ByteBuffer,
    threads: Int,
    exactThreads: Boolean = false
): TfliteModel {
    val threads = if (exactThreads) threads.coerceIn(1, 8) else maxAiThreads(threads)
    val attempts: List<() -> List<Delegate>> = when (pack.selectedCompute(context)) {
        ComputeBackend.CPU -> listOf({ emptyList() })
        ComputeBackend.GPU -> listOf(
            { listOfNotNull(gpuDelegate()) },
            { emptyList() }
        )
        ComputeBackend.NPU -> listOf(
            { listOf(npuDelegate()) },
            { emptyList() }
        )
        ComputeBackend.HETEROGENEOUS -> listOf(
            { listOfNotNull(gpuDelegate()) },
            { listOf(npuDelegate()) },
            { emptyList() }
        )
    }
    var lastError: Throwable? = null
    for (attempt in attempts) {
        var delegates: List<Delegate> = emptyList()
        try {
            delegates = attempt()
            if (delegates.isEmpty() && attempts.size > 1 && attempt !== attempts.last()) {
                continue
            }
            model.rewind()
            val options = Interpreter.Options().setNumThreads(threads).setUseXNNPACK(true)
            delegates.forEach { options.addDelegate(it) }
            return TfliteModel(Interpreter(model, options), delegates)
        } catch (error: Throwable) {
            lastError = error
            delegates.forEach { delegate ->
                when (delegate) {
                    is GpuDelegate -> runCatching { delegate.close() }
                    is NnApiDelegate -> runCatching { delegate.close() }
                }
            }
        }
    }
    throw lastError ?: IllegalStateException("AI model unavailable")
}

private fun ortOptions(
    backend: ComputeBackend,
    attempt: Int,
    threads: Int,
    lowMemory: Boolean,
    forcePlainCpu: Boolean = false
): OrtSession.SessionOptions {
    val options = OrtSession.SessionOptions()
    if (forcePlainCpu) {
        options.setIntraOpNumThreads(threads)
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        return options
    }
    if (lowMemory) {
        options.setInterOpNumThreads(1)
        options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.SEQUENTIAL)
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.BASIC_OPT)
        options.setMemoryPatternOptimization(false)
        options.setCPUArenaAllocator(false)
    } else {
        options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        options.setExecutionMode(OrtSession.SessionOptions.ExecutionMode.PARALLEL)
        options.setInterOpNumThreads(threads)
        options.setMemoryPatternOptimization(true)
        options.setCPUArenaAllocator(true)
        runCatching { options.addConfigEntry("session.set_denormal_as_zero", "1") }
    }
    fun xnnpack() {
        options.setIntraOpNumThreads(1)
        runCatching { options.addConfigEntry("session.intra_op.allow_spinning", "0") }
        options.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
    }
    fun nnapi() {
        options.setIntraOpNumThreads(threads)
        options.addNnapi(EnumSet.of(NNAPIFlags.CPU_DISABLED, NNAPIFlags.USE_FP16))
    }
    when (backend) {
        ComputeBackend.CPU -> when (attempt) {
            0 -> if (lowMemory) options.setIntraOpNumThreads(threads) else xnnpack()
            else -> options.setIntraOpNumThreads(threads)
        }
        ComputeBackend.GPU, ComputeBackend.NPU -> when (attempt) {
            0 -> nnapi()
            1 -> if (lowMemory) options.setIntraOpNumThreads(threads) else xnnpack()
            else -> options.setIntraOpNumThreads(threads)
        }
        ComputeBackend.HETEROGENEOUS -> when (attempt) {
            0 -> {
                nnapi()
                options.setIntraOpNumThreads(1)
                runCatching {
                    options.addConfigEntry("session.intra_op.allow_spinning", "0")
                }
                runCatching {
                    options.addXnnpack(mapOf("intra_op_num_threads" to threads.toString()))
                }
            }
            1 -> nnapi()
            2 -> if (lowMemory) options.setIntraOpNumThreads(threads) else xnnpack()
            else -> options.setIntraOpNumThreads(threads)
        }
    }
    return options
}

private fun ortAttemptCount(backend: ComputeBackend): Int = when (backend) {
    ComputeBackend.CPU -> 2
    ComputeBackend.GPU -> 3
    ComputeBackend.NPU -> 3
    ComputeBackend.HETEROGENEOUS -> 4
}

fun createOrtSession(
    context: Context,
    pack: OptionalModelPack,
    model: ByteArray,
    threads: Int,
    lowMemory: Boolean = false,
    forcePlainCpu: Boolean = false,
    exactThreads: Boolean = false
): OrtSession {
    val backend = pack.selectedCompute(context)
    val threads = if (exactThreads) threads.coerceIn(1, 8) else maxAiThreads(threads)
    var lastError: Throwable? = null
    val attempts = if (forcePlainCpu) 1 else ortAttemptCount(backend)
    for (attempt in 0 until attempts) {
        val options = try {
            ortOptions(backend, attempt, threads, lowMemory, forcePlainCpu)
        } catch (error: Throwable) {
            lastError = error
            continue
        }
        try {
            return OrtEnvironment.getEnvironment().createSession(model, options)
        } catch (error: Throwable) {
            lastError = error
        } finally {
            runCatching { options.close() }
        }
    }
    throw lastError ?: IllegalStateException("AI model unavailable")
}

fun createOrtSession(
    context: Context,
    pack: OptionalModelPack,
    modelPath: String,
    threads: Int,
    lowMemory: Boolean = false,
    forcePlainCpu: Boolean = false,
    exactThreads: Boolean = false
): OrtSession {
    val backend = pack.selectedCompute(context)
    val threads = if (exactThreads) threads.coerceIn(1, 8) else maxAiThreads(threads)
    var lastError: Throwable? = null
    val attempts = if (forcePlainCpu) 1 else ortAttemptCount(backend)
    for (attempt in 0 until attempts) {
        val options = try {
            ortOptions(backend, attempt, threads, lowMemory, forcePlainCpu)
        } catch (error: Throwable) {
            lastError = error
            continue
        }
        try {
            return OrtEnvironment.getEnvironment().createSession(modelPath, options)
        } catch (error: Throwable) {
            lastError = error
        } finally {
            runCatching { options.close() }
        }
    }
    throw lastError ?: IllegalStateException("AI model unavailable")
}
