package ru.tsaplev.app.compilation


sealed class CompilationTelescopeFrame(val vars: MutableList<String> = mutableListOf()) {
    class Function(val parameters: List<String>): CompilationTelescopeFrame()
    class LocalScope: CompilationTelescopeFrame()
    class Main(): CompilationTelescopeFrame()
}