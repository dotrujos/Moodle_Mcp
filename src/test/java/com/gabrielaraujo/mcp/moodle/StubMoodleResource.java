package com.gabrielaraujo.mcp.moodle;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

import java.util.Map;

/** Sobe o {@link StubMoodle} e aponta {@code moodle.site} para ele. */
public class StubMoodleResource implements QuarkusTestResourceLifecycleManager {

    @Override
    public Map<String, String> start() {
        return Map.of("moodle.site", StubMoodle.INSTANCE.iniciar());
    }

    @Override
    public void stop() {
        // o servidor é compartilhado entre as classes de teste; morre com a JVM
    }
}
