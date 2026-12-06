package ru.tsaplev.app.compilation

class FunctionTracker {
    private val stack: MutableList<MutableMap<String, String>> = mutableListOf(mutableMapOf())
    private var functionCount = 0;

    fun enterFunction(name: String) {
        stack.add(mutableMapOf())
    }

    fun declareFunction(name: String) {
        stack.last()[name] = "F${functionCount++}_$name"
    }

    fun leaveFunction() {
        stack.removeAt(stack.lastIndex)
    }

    fun getFunctionLabel(name: String): String {
        for (s in stack.reversed()) {
            if (s.containsKey(name)) {
                return s[name]!!
            }
        }
        throw IllegalArgumentException("Function '$name' does not exist")
    }

}