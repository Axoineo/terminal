package dev.terminalworkspace.core.data.local

/** Small JNI bridge to the pinned Apache-2.0 Termux PTY helper; not a package/runtime installer. */
internal object NativePty {
    init {
        System.loadLibrary("terminal_local")
    }

    external fun createSubprocess(
        cwd: String,
        args: Array<String>,
        envVars: Array<String>,
        processId: IntArray,
        rows: Int,
        columns: Int,
    ): Int

    external fun resize(fd: Int, rows: Int, columns: Int, widthPixels: Int, heightPixels: Int)

    /** Kernel PTY dimensions as rows, columns, width pixels, height pixels. */
    external fun getWindowSize(fd: Int): IntArray

    /** Returns [Int.MIN_VALUE] while alive; otherwise reaps the child and returns its exit status. */
    external fun pollExit(processId: Int): Int

    /** Only call under the same process lock as pollExit, before it has reaped the child. */
    external fun terminate(processId: Int)

    /** Startup failure cleanup before a descriptor has been adopted by ParcelFileDescriptor. */
    external fun abandon(processId: Int, fd: Int)
}
