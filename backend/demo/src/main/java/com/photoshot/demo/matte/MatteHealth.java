package com.photoshot.demo.matte;

public record MatteHealth(
        boolean available,
        String engine,
        String message,
        boolean qualityReady,
        String qualityEngine
) {
}
