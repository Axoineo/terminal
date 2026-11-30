/*
 * Adapted from Termux terminal-emulator/src/main/jni/termux.c at
 * 8629e632fcb95da272221be327db653fb24befe9 (Apache-2.0 library exception).
 * Original terminal implementation: Android Open Source Project, Jack Palevich,
 * and Termux contributors. Upstream file has no per-file copyright header.
 * See UPSTREAM.md and LICENSE-APACHE-2.0.txt in this directory.
 * Local changes: narrowed system-shell API, JNI/FD cleanup, checked startup error
 * pipe, async-signal-safe child path, EINTR handling, and locked nonblocking reaping.
 */
#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <limits.h>
#include <poll.h>
#include <signal.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/resource.h>
#include <sys/wait.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>

#define UNUSED(x) x __attribute__((__unused__))
#define STILL_RUNNING INT_MIN
#define MAX_ARGUMENTS 64
#define STARTUP_TIMEOUT_MS 3000

static int throw_io(JNIEnv *env, const char *message) {
    if (!(*env)->ExceptionCheck(env)) {
        jclass type = (*env)->FindClass(env, "java/io/IOException");
        if (type) (*env)->ThrowNew(env, type, message);
    }
    return -1;
}

static int throw_errno(JNIEnv *env, const char *operation, int error) {
    char message[256];
    snprintf(message, sizeof(message), "%s: %s", operation, strerror(error));
    return throw_io(env, message);
}

static void free_strings(char **strings) {
    if (!strings) return;
    for (char **cursor = strings; *cursor; ++cursor) free(*cursor);
    free(strings);
}

static char **copy_strings(JNIEnv *env, jobjectArray source) {
    if (!source) {
        throw_io(env, "Missing subprocess arguments or environment");
        return NULL;
    }
    jsize count = (*env)->GetArrayLength(env, source);
    if (count < 1 || count > MAX_ARGUMENTS) {
        throw_io(env, "Invalid subprocess argument or environment count");
        return NULL;
    }
    char **result = calloc((size_t) count + 1, sizeof(char *));
    if (!result) {
        throw_io(env, "Cannot allocate subprocess arguments");
        return NULL;
    }
    for (jsize index = 0; index < count; ++index) {
        jstring value = (jstring) (*env)->GetObjectArrayElement(env, source, index);
        if (!value || (*env)->ExceptionCheck(env)) {
            if (value) (*env)->DeleteLocalRef(env, value);
            free_strings(result);
            throw_io(env, "Null subprocess argument");
            return NULL;
        }
        const char *utf8 = (*env)->GetStringUTFChars(env, value, NULL);
        if (!utf8) {
            (*env)->DeleteLocalRef(env, value);
            free_strings(result);
            return NULL;
        }
        result[index] = strdup(utf8);
        (*env)->ReleaseStringUTFChars(env, value, utf8);
        (*env)->DeleteLocalRef(env, value);
        if (!result[index]) {
            free_strings(result);
            throw_io(env, "Cannot copy subprocess argument");
            return NULL;
        }
    }
    return result;
}

struct startup_error { int stage; int error; };

/* Only async-signal-safe functions between fork and exec in this multithreaded app. */
static void child_failure(int pipe_fd, int stage) {
    struct startup_error failure = { stage, errno };
    const char *bytes = (const char *) &failure;
    size_t remaining = sizeof(failure);
    while (remaining) {
        ssize_t count = write(pipe_fd, bytes, remaining);
        if (count > 0) { bytes += count; remaining -= (size_t) count; }
        else if (count < 0 && errno == EINTR) continue;
        else break;
    }
    _exit(127);
}

static void terminate_unreaped(pid_t pid) {
    /* The caller retains an unreaped child, so its PID cannot yet be recycled. */
    kill(-pid, SIGKILL);
    kill(pid, SIGKILL);
}

static void reap_blocking(pid_t pid) {
    int status;
    while (waitpid(pid, &status, 0) < 0 && errno == EINTR) {}
}

static int64_t monotonic_ms(void) {
    struct timespec current;
    clock_gettime(CLOCK_MONOTONIC, &current);
    return (int64_t) current.tv_sec * 1000 + current.tv_nsec / 1000000;
}

static int create_subprocess(JNIEnv *env, const char *cwd, char *const argv[],
        char *const envp[], int *process_id, jint rows, jint columns) {
    int master = -1;
    int error_pipe[2] = {-1, -1};
    pid_t pid = -1;
    const char *operation = "Cannot start the local PTY";
    int saved_error = 0;
    master = open("/dev/ptmx", O_RDWR | O_CLOEXEC | O_NONBLOCK);
    if (master < 0) { operation = "Cannot open /dev/ptmx"; goto failed; }
    char slave_name[64];
    if (grantpt(master) || unlockpt(master)) {
        operation = "Cannot grant or unlock PTY"; goto failed;
    }
    int name_error = ptsname_r(master, slave_name, sizeof(slave_name));
    if (name_error != 0) {
        if (name_error > 0) errno = name_error;
        operation = "Cannot resolve PTY slave"; goto failed;
    }

    /* Upstream UTF-8 mode and disabled Ctrl-S flow control. */
    struct termios terminal;
    if (tcgetattr(master, &terminal) != 0) { operation = "Cannot read PTY attributes"; goto failed; }
    terminal.c_iflag |= IUTF8;
    terminal.c_iflag &= ~(IXON | IXOFF);
    if (tcsetattr(master, TCSANOW, &terminal) != 0) { operation = "Cannot set PTY attributes"; goto failed; }
    struct winsize size = { .ws_row = (unsigned short) rows, .ws_col = (unsigned short) columns };
    if (ioctl(master, TIOCSWINSZ, &size) != 0) { operation = "Cannot set initial PTY dimensions"; goto failed; }
    if (pipe2(error_pipe, O_CLOEXEC) != 0) { operation = "Cannot create PTY startup pipe"; goto failed; }
    struct rlimit fd_limit;
    if (getrlimit(RLIMIT_NOFILE, &fd_limit) != 0 || fd_limit.rlim_cur > INT_MAX) {
        errno = EOVERFLOW; operation = "Cannot determine inherited descriptor limit"; goto failed;
    }
    pid = fork();
    if (pid < 0) { operation = "Cannot fork local shell"; goto failed; }
    if (pid == 0) {
        close(error_pipe[0]);
        sigset_t signals;
        sigfillset(&signals);
        if (sigprocmask(SIG_UNBLOCK, &signals, NULL) != 0) child_failure(error_pipe[1], 1);
        /* Ignored signal dispositions survive exec. Do not inherit the VM's ignored SIGPIPE or
         * job-control dispositions into an interactive shell. Caught handlers reset at exec. */
        struct sigaction defaults = { .sa_handler = SIG_DFL };
        sigemptyset(&defaults.sa_mask);
        const int reset_signals[] = {SIGPIPE, SIGINT, SIGQUIT, SIGTERM, SIGHUP, SIGCHLD, SIGTSTP, SIGTTIN, SIGTTOU};
        for (size_t index = 0; index < sizeof(reset_signals) / sizeof(reset_signals[0]); ++index) {
            if (sigaction(reset_signals[index], &defaults, NULL) != 0) child_failure(error_pipe[1], 1);
        }
        if (setsid() < 0) child_failure(error_pipe[1], 2);
        close(master);
        int slave = open(slave_name, O_RDWR);
        if (slave < 0) child_failure(error_pipe[1], 3);
        if (dup2(slave, STDIN_FILENO) < 0 || dup2(slave, STDOUT_FILENO) < 0 ||
                dup2(slave, STDERR_FILENO) < 0) child_failure(error_pipe[1], 4);
        if (slave > STDERR_FILENO) close(slave);

        /* Do not leak app sockets, databases, or native descriptors into the shell. Keep the
         * startup pipe until exec. Do not probe close_range: Android 8's seccomp filter can kill
         * the child with SIGSYS before an unsupported syscall returns an errno. The bounded
         * close loop works on the minimum API and avoids allocator locks after fork. */
        for (int fd = 3; fd < (int) fd_limit.rlim_cur; ++fd) {
            if (fd != error_pipe[1]) close(fd);
        }
        if (chdir(cwd) != 0) child_failure(error_pipe[1], 5);
        execve(argv[0], argv, envp);
        child_failure(error_pipe[1], 6);
    }

    close(error_pipe[1]);
    error_pipe[1] = -1;
    int64_t deadline = monotonic_ms() + STARTUP_TIMEOUT_MS;
    struct startup_error startup = {0, 0};
    for (;;) {
        int64_t remaining = deadline - monotonic_ms();
        if (remaining <= 0) { errno = ETIMEDOUT; operation = "Local shell startup timed out"; goto failed; }
        struct pollfd descriptor = { .fd = error_pipe[0], .events = POLLIN };
        int ready = poll(&descriptor, 1, (int) remaining);
        if (ready < 0 && errno == EINTR) continue;
        if (ready < 0) { operation = "Cannot wait for local shell startup"; goto failed; }
        if (ready == 0) { errno = ETIMEDOUT; operation = "Local shell startup timed out"; goto failed; }
        ssize_t count = read(error_pipe[0], &startup, sizeof(startup));
        if (count < 0 && errno == EINTR) continue;
        if (count == 0) break; /* O_CLOEXEC closed the pipe: exec succeeded. */
        if (count != sizeof(startup)) { errno = EIO; operation = "Invalid local shell startup response"; goto failed; }
        errno = startup.error;
        const char *stages[] = { "Local shell startup failed", "Cannot unblock shell signals",
            "Cannot create shell session", "Cannot open PTY slave", "Cannot attach PTY streams",
            "Cannot enter local shell home", "Cannot execute local shell" };
        operation = startup.stage >= 1 && startup.stage <= 6 ? stages[startup.stage] : stages[0];
        goto failed;
    }
    close(error_pipe[0]);
    *process_id = (int) pid;
    return master;

failed:
    saved_error = errno;
    if (error_pipe[0] >= 0) close(error_pipe[0]);
    if (error_pipe[1] >= 0) close(error_pipe[1]);
    if (pid > 0) { terminate_unreaped(pid); reap_blocking(pid); }
    if (master >= 0) close(master);
    return throw_errno(env, operation, saved_error);
}

JNIEXPORT jint JNICALL Java_dev_terminalworkspace_core_data_local_NativePty_createSubprocess(
        JNIEnv *env, jclass UNUSED(clazz), jstring cwd, jobjectArray args,
        jobjectArray env_vars, jintArray process_ids, jint rows, jint columns) {
    if (!cwd || !process_ids || (*env)->GetArrayLength(env, process_ids) != 1 ||
            rows < 1 || rows > 1000 || columns < 1 || columns > 1000) {
        return throw_io(env, "Invalid local PTY startup parameters");
    }
    char **argv = copy_strings(env, args);
    if (!argv) return -1;
    if (argv[0][0] != '/') {
        free_strings(argv);
        return throw_io(env, "Local shell executable must have an absolute path");
    }
    char **envp = copy_strings(env, env_vars);
    if (!envp) { free_strings(argv); return -1; }
    const char *cwd_utf8 = (*env)->GetStringUTFChars(env, cwd, NULL);
    if (!cwd_utf8) { free_strings(argv); free_strings(envp); return -1; }
    int pid = 0;
    int result = create_subprocess(env, cwd_utf8, argv, envp, &pid, rows, columns);
    (*env)->ReleaseStringUTFChars(env, cwd, cwd_utf8);
    free_strings(argv);
    free_strings(envp);
    if (result >= 0) {
        jint value = pid;
        (*env)->SetIntArrayRegion(env, process_ids, 0, 1, &value);
        if ((*env)->ExceptionCheck(env)) {
            terminate_unreaped(pid);
            reap_blocking(pid);
            close(result);
            return -1;
        }
    }
    return result;
}

JNIEXPORT void JNICALL Java_dev_terminalworkspace_core_data_local_NativePty_resize(
        JNIEnv *env, jclass UNUSED(clazz), jint fd, jint rows, jint columns, jint width, jint height) {
    if (fd < 0 || rows < 1 || rows > 1000 || columns < 1 || columns > 1000 ||
            width < 0 || width > 65535 || height < 0 || height > 65535) {
        throw_io(env, "Invalid local PTY dimensions"); return;
    }
    struct winsize size = { .ws_row = (unsigned short) rows, .ws_col = (unsigned short) columns,
        .ws_xpixel = (unsigned short) width, .ws_ypixel = (unsigned short) height };
    int result;
    do { result = ioctl(fd, TIOCSWINSZ, &size); } while (result < 0 && errno == EINTR);
    if (result < 0) throw_errno(env, "Cannot resize local PTY", errno);
}

JNIEXPORT jintArray JNICALL Java_dev_terminalworkspace_core_data_local_NativePty_getWindowSize(
        JNIEnv *env, jclass UNUSED(clazz), jint fd) {
    if (fd < 0) {
        throw_io(env, "Invalid local PTY descriptor");
        return NULL;
    }
    struct winsize size = {0};
    int status;
    do { status = ioctl(fd, TIOCGWINSZ, &size); } while (status < 0 && errno == EINTR);
    if (status < 0) {
        throw_errno(env, "Cannot read local PTY dimensions", errno);
        return NULL;
    }
    const jint values[] = {size.ws_row, size.ws_col, size.ws_xpixel, size.ws_ypixel};
    jintArray dimensions = (*env)->NewIntArray(env, 4);
    if (!dimensions) return NULL;
    (*env)->SetIntArrayRegion(env, dimensions, 0, 4, values);
    return dimensions;
}

JNIEXPORT jint JNICALL Java_dev_terminalworkspace_core_data_local_NativePty_pollExit(
        JNIEnv *env, jclass UNUSED(clazz), jint pid) {
    if (pid <= 0) return throw_io(env, "Invalid local shell process");
    siginfo_t info;
    memset(&info, 0, sizeof(info));
    int result;
    do { result = waitid(P_PID, (id_t) pid, &info, WEXITED | WNOHANG | WNOWAIT); }
    while (result < 0 && errno == EINTR);
    if (result < 0) return throw_errno(env, "Cannot inspect local shell exit", errno);
    if (info.si_pid == 0) return STILL_RUNNING;
    /* The dead session leader remains unreaped until its group is terminated, so a recycled PID
     * cannot name another process group. Kotlin serializes this method with explicit termination. */
    kill(-pid, SIGKILL);
    int status;
    do { result = waitpid(pid, &status, 0); } while (result < 0 && errno == EINTR);
    if (result < 0) return throw_errno(env, "Cannot reap local shell", errno);
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return -WTERMSIG(status);
    return throw_io(env, "Unexpected local shell exit status");
}

JNIEXPORT void JNICALL Java_dev_terminalworkspace_core_data_local_NativePty_terminate(
        JNIEnv *env, jclass UNUSED(clazz), jint pid) {
    if (pid <= 0) { throw_io(env, "Invalid local shell process"); return; }
    terminate_unreaped(pid);
}

JNIEXPORT void JNICALL Java_dev_terminalworkspace_core_data_local_NativePty_abandon(
        JNIEnv *env, jclass UNUSED(clazz), jint pid, jint fd) {
    if (pid <= 0) { throw_io(env, "Invalid local shell process"); return; }
    terminate_unreaped(pid);
    if (fd >= 0) close(fd);
    reap_blocking(pid);
}
