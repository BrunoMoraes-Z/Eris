// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

class FakePatchOnlyRunnerTest extends PatchOnlyRunnerContract {

    @Override
    PatchOnlyRunner runner(boolean succeeds) {
        return succeeds ? new FakePatchOnlyRunner(TINY) : FakePatchOnlyRunner.failing("boom");
    }

    @Override
    Path launcher(boolean succeeds) throws IOException {
        return Files.write(tmp.resolve("launcher.jar"), new byte[] {1});
    }
}
