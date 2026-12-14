package ru.tsaplev.app.compilation

import ru.tsaplev.app.ASTNode
import ru.tsaplev.app.ASTVisitor
import ru.tsaplev.app.ASTreeNodes.ASTVarDecl
import ru.tsaplev.app.ASTreeNodes.ASTScope
import ru.tsaplev.app.ASTreeNodes.ASTArray
import ru.tsaplev.app.ASTreeNodes.ASTAssign
import ru.tsaplev.app.ASTreeNodes.ASTBinOP
import ru.tsaplev.app.ASTreeNodes.ASTBlock
import ru.tsaplev.app.ASTreeNodes.ASTConst
import ru.tsaplev.app.ASTreeNodes.ASTDo
import ru.tsaplev.app.ASTreeNodes.ASTElem
import ru.tsaplev.app.ASTreeNodes.ASTFuncCall
import ru.tsaplev.app.ASTreeNodes.ASTFuncDecl
import ru.tsaplev.app.ASTreeNodes.ASTIf
import ru.tsaplev.app.ASTreeNodes.ASTRead
import ru.tsaplev.app.ASTreeNodes.ASTSeq
import ru.tsaplev.app.ASTreeNodes.ASTSet
import ru.tsaplev.app.ASTreeNodes.ASTSkip
import ru.tsaplev.app.ASTreeNodes.ASTString
import ru.tsaplev.app.ASTreeNodes.ASTLength
import ru.tsaplev.app.ASTreeNodes.ASTReturn
import ru.tsaplev.app.ASTreeNodes.ASTSwitch
import ru.tsaplev.app.ASTreeNodes.ASTSExp
import ru.tsaplev.app.ASTreeNodes.ASTVar
import ru.tsaplev.app.ASTreeNodes.ASTWhile
import ru.tsaplev.app.execution.DataValue
import ru.tsaplev.app.execution.stackMachine.Location
import ru.tsaplev.app.compilation.MatchCompilation.MatchPatternVisitor
import ru.tsaplev.app.execution.stackMachine.MachineInstruction
import kotlin.collections.iterator

class CompilationVisitor: ASTVisitor {
    var instructions = mutableListOf<MachineInstruction>()
    var labelCount = 0

    val telescope = CompilationTelescope()
    val funcs = FunctionTracker()
    val funcDeferer = FunctionCreationDeferer()

    private fun add(instruction: MachineInstruction) {
        instructions.add(instruction)
    }

    private fun addAll(instructionsS: List<MachineInstruction>) {
        instructions.addAll(instructionsS)
    }

    override fun visit(node: ASTScope) {
        telescope.enterLocalScope()
        node.declarations.forEach { it.visit(this) }
        node.body.visit(this)
        telescope.leaveScope()
    }

    override fun visit(node: ASTFuncDecl) {
        funcs.declareFunction(node.name)

        funcDeferer.storeInstructions(instructions)
        instructions = mutableListOf()

        telescope.enterFunction(node.parameters)
        funcs.enterFunction(node.name)
        node.body.visit(this)
        emitReturn(null)
        instructions.add(0, MachineInstruction.OPEN_FRAME(telescope.maxLocalCount, node.parameters.size))
        instructions.add(0, MachineInstruction.LABEL(funcs.getFunctionLabel(node.name)))
        funcs.leaveFunction()

        funcDeferer.deferFunctionCreation(instructions)
        telescope.leaveFunction()
        instructions = funcDeferer.popInstructions()
    }

    override fun visit(node: ASTReturn) {
        require(telescope.inFunction()) { "Return outside a function" }
        emitReturn(node.value)
    }

    private fun emitReturn(value: ASTNode?) {
        if (value == null) add(MachineInstruction.CONST(0)) else value.visit(this)
        add(MachineInstruction.ST(Location.Global("_")))
        add(MachineInstruction.LEAVE())
        add(MachineInstruction.RETURN())
    }

    override fun visit(node: ASTBlock) {
        telescope.enterLocalScope()
        node.statements.forEach { it.visit(this) }
        telescope.leaveScope()
    }

    override fun visit(node: ASTVarDecl) {
        node.initialValue.visit(this)
        telescope.declareVariable(node.name)
        add(MachineInstruction.ST(telescope.getVarPosition(node.name)))
    }

    override fun visit(node: ASTBinOP) {
        add(MachineInstruction.BINOP(node.binop))
    }

    override fun visit(node: ASTConst) {
        val value = node.value
        if (value is DataValue.IntValue)
            add(MachineInstruction.CONST(value.value))
        else
            throw IllegalArgumentException("Expected int value, got ${node.value}")
    }

    override fun visit(node: ASTFuncCall) {
        if (node.name == "write") {
            require(node.arguments.size == 1 && !node.asExpression) { "write must be a one-argument statement" }
            node.arguments.single().visit(this)
            add(MachineInstruction.WRITE())
        } else {
            val label = funcs.getFunctionLabel(node.name)
            node.arguments.forEach {
                it.visit(this)
            }
            add(MachineInstruction.CALL(label))
            if (node.asExpression) {
                add(MachineInstruction.LD(Location.Global("_")))
            }
        }
    }

    override fun visit(node: ASTRead) {
        add(MachineInstruction.READ())
        add(MachineInstruction.ST(telescope.getVarPosition(node.varName)))
    }

    override fun visit(node: ASTAssign) {
        add(MachineInstruction.ST(telescope.getVarPosition(node.name)))
    }

    override fun visit(node: ASTVar) {
        add(MachineInstruction.LD(telescope.getVarPosition(node.name)))
    }

    override fun visit(node: ASTIf) {
        node.cond.visit(this)
        val elseLabelName = "IF-ELSE ${labelCount++}"
        val endLabelName = "IF-END ${labelCount++}"

        add(MachineInstruction.JZ(elseLabelName))
        node.thenBranch.visit(this)
        add(MachineInstruction.JMP(endLabelName))
        add(MachineInstruction.LABEL(elseLabelName))
        node.elseBranch?.visit(this)
        add(MachineInstruction.LABEL(endLabelName))
    }

    override fun visit(node: ASTWhile) {
        val loopStartLabel = "WHILE-START ${labelCount++}"
        val loopConditionLabel = "WHILE-CONDITION ${labelCount++}"

        add(MachineInstruction.JMP(loopConditionLabel))

        add(MachineInstruction.LABEL(loopStartLabel))
        node.body.visit(this)

        add(MachineInstruction.LABEL(loopConditionLabel))
        node.cond.visit(this)
        add(MachineInstruction.JNZ(loopStartLabel))

    }

    override fun visit(node: ASTDo) {
        val loopStartLabel = "DO-WHILE-START ${labelCount++}"

        add(MachineInstruction.LABEL(loopStartLabel))
        node.body.visit(this)
        node.cond.visit(this)
        add(MachineInstruction.JNZ(loopStartLabel))
    }

    override fun visit(node: ASTSkip) {

    }

    override fun visit(node: ASTSeq) {
        // Already visited
    }

    override fun visit(node: ASTString) {
        add(MachineInstruction.STRING(node.value))
    }

    override fun visit(node: ASTArray) {
        add(MachineInstruction.ARRAY(node.elems.size))
    }

    override fun visit(node: ASTElem) {
        add(MachineInstruction.ELEM())
    }

    override fun visit(node: ASTSet) {
        add(MachineInstruction.SET())
    }

    override fun visit(node: ASTLength) {
        add(MachineInstruction.LENGTH())
    }

    override fun visit(node: ASTSwitch) {
        node.scrutinee.visit(this)

        val endLabel = "MATCH-END ${labelCount++}"
        node.branches.forEach {
            add(MachineInstruction.DUP())
            val lNum = labelCount++
            val lPref = "MATCH-CASE ${lNum}"
            val vis = MatchPatternVisitor(lPref)
            vis.visit(it.first)
            vis.getBindings(it.first)
            addAll(vis.instructions)
            add(MachineInstruction.JMP("MATCH-CASE-START ${lNum}"))
            for (i in (0..vis.maxDropDepth).reversed()) {
                add(MachineInstruction.DROP())
                add(MachineInstruction.LABEL("${lPref}_${i}"))
            }

            add(MachineInstruction.JMP("MATCH-CASE-END ${lNum}"))
            add(MachineInstruction.LABEL("MATCH-CASE-START ${lNum}"))

            add(MachineInstruction.SCOPE())
            telescope.enterLocalScope()
            for (binding in vis.bindingPaths.paths) {
                add(MachineInstruction.DUP())
                for (index in binding.value) {
                    add(MachineInstruction.CONST(index))
                    add(MachineInstruction.ELEM())
                }
                telescope.declareVariable(binding.key)
                add(MachineInstruction.ST(telescope.getVarPosition(binding.key)))
            }
            add(MachineInstruction.DROP())

            telescope.enterLocalScope()

            it.second.visit(this)

            telescope.leaveScope()
            telescope.leaveScope()

            add(MachineInstruction.JMP(endLabel))

            add(MachineInstruction.LABEL("MATCH-CASE-END ${lNum}"))
        }

        add(MachineInstruction.MF())

        add(MachineInstruction.LABEL(endLabel))
    }

    override fun visit(node: ASTSExp) {
        add(MachineInstruction.SEXP(node.name, node.elems.size))
    }

    fun completeInstructions(): List<MachineInstruction> {
        val ans = funcDeferer.defineFunctions()
        ans.add(0, MachineInstruction.JMP("MAIN"))
        ans.add(MachineInstruction.LABEL("MAIN"))
        ans.addAll(instructions)
        return ans
    }
}
