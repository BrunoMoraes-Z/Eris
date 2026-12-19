// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

/**
 * A failure the bootstrap reports to the user and turns into a process exit code. Exit codes are
 * stable and documented here; scripts may rely on them. {@code 1} and {@code 2} are left to the JVM
 * and to server crashes.
 *
 * <table>
 *   <caption>Exit codes</caption>
 *   <tr><td>10</td><td>{@link UnsupportedJava}</td></tr>
 *   <tr><td>11</td><td>{@link InvalidServerDirectory}</td></tr>
 *   <tr><td>12</td><td>{@link UsageError}</td></tr>
 *   <tr><td>20</td><td>{@link NetworkFailure}</td></tr>
 *   <tr><td>21</td><td>{@link ChecksumMismatch}</td></tr>
 *   <tr><td>22</td><td>{@link RuntimeNotPrepared}</td></tr>
 *   <tr><td>30</td><td>{@link InstallerFailed}</td></tr>
 *   <tr><td>40</td><td>{@link LauncherNotFound}</td></tr>
 *   <tr><td>41</td><td>{@link LaunchFailed}</td></tr>
 * </table>
 */
public abstract sealed class ErisException extends RuntimeException
        permits ErisException.UnsupportedJava,
                ErisException.InvalidServerDirectory,
                ErisException.UsageError,
                ErisException.NetworkFailure,
                ErisException.ChecksumMismatch,
                ErisException.RuntimeNotPrepared,
                ErisException.InstallerFailed,
                ErisException.LauncherNotFound,
                ErisException.LaunchFailed {

    private static final long serialVersionUID = 1L;

    private final int exitCode;

    private ErisException(int exitCode, String message, Throwable cause) {
        super(message, cause);
        this.exitCode = exitCode;
    }

    /** The stable process exit code for this failure. */
    public final int exitCode() {
        return exitCode;
    }

    /** The running Java is older than the release needs. */
    public static final class UnsupportedJava extends ErisException {
        private static final long serialVersionUID = 1L;

        public UnsupportedJava(int running, int required) {
            super(
                    10,
                    "Java "
                            + required
                            + " or newer is required, but this is Java "
                            + running
                            + ". Start Eris with a Java "
                            + required
                            + " runtime.",
                    null);
        }
    }

    /** The working directory cannot be used as a server directory. */
    public static final class InvalidServerDirectory extends ErisException {
        private static final long serialVersionUID = 1L;

        public InvalidServerDirectory(String message) {
            super(11, message, null);
        }
    }

    /** An Eris option is unknown or malformed. */
    public static final class UsageError extends ErisException {
        private static final long serialVersionUID = 1L;

        public UsageError(String message) {
            super(12, message, null);
        }
    }

    /** A download failed. */
    public static final class NetworkFailure extends ErisException {
        private static final long serialVersionUID = 1L;

        public NetworkFailure(String message, Throwable cause) {
            super(20, message, cause);
        }
    }

    /** A downloaded or prepared file does not match its pinned or locked hash or size. */
    public static final class ChecksumMismatch extends ErisException {
        private static final long serialVersionUID = 1L;

        public ChecksumMismatch(String message) {
            super(21, message, null);
        }
    }

    /** {@code --eris-verify} found no usable prepared runtime. */
    public static final class RuntimeNotPrepared extends ErisException {
        private static final long serialVersionUID = 1L;

        public RuntimeNotPrepared(String message) {
            super(22, message, null);
        }
    }

    /** The NeoForge installer did not finish successfully. */
    public static final class InstallerFailed extends ErisException {
        private static final long serialVersionUID = 1L;

        public InstallerFailed(String message, Throwable cause) {
            super(30, message, cause);
        }
    }

    /** No {@link ServerLauncher} is available for the release's Minecraft version. */
    public static final class LauncherNotFound extends ErisException {
        private static final long serialVersionUID = 1L;

        public LauncherNotFound(String message) {
            super(40, message, null);
        }
    }

    /** The server launcher threw while starting the server. */
    public static final class LaunchFailed extends ErisException {
        private static final long serialVersionUID = 1L;

        public LaunchFailed(String message, Throwable cause) {
            super(41, message, cause);
        }
    }
}
