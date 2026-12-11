package com.dwinovo.numen.api.db;

import java.nio.file.Path;

/** H2 上的全套用例。 */
class H2DatabaseTest extends DatabaseTestBase {

    @Override
    Backend backend(Path dir) {
        return Engine.H2.backend(dir);
    }
}
