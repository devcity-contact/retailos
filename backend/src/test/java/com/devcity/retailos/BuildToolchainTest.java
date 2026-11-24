package com.devcity.retailos;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Proves the Gradle toolchain runs the code on Java 25 (SET-02). */
class BuildToolchainTest {

    @Test
    void runsOnJava25() {
        assertEquals(25, Runtime.version().feature());
    }
}
