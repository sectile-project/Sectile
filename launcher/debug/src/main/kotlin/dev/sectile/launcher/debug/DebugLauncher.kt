package dev.sectile.launcher.debug

import dev.sectile.boot.bootServer

fun main() {
    println("Debug Launcher Starting...")

    // No isolation in debug mode
    bootServer(Thread.currentThread().contextClassLoader, System.currentTimeMillis())
}
