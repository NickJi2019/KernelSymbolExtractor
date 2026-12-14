package io.github.nickji2019.kernelsymbolextractor.internal.code

import io.github.nickji2019.kernelsymbolextractor.api.CodeMemberRelationId
import io.github.nickji2019.kernelsymbolextractor.api.Aarch64Instruction

internal data class CodeFunctionRole(val id: CodeMemberRelationId, val role: String,
    val symbolNames: Set<String>)

internal data class CodeMemberRecipe(val id: CodeMemberRelationId,
    val memberLabel: String, val confidence: io.github.nickji2019.kernelsymbolextractor.api.CodeSemanticConfidence,
    val roles: List<CodeFunctionRole>)

/** Recipes describe instruction roles only; numeric byte offsets come from Image dataflow. */
internal object CodeMemberRelationRecipes {
    private val cred = CodeMemberRecipe(CodeMemberRelationId.CRED, "cred",
        io.github.nickji2019.kernelsymbolextractor.api.CodeSemanticConfidence.HIGH,
        listOf(
            CodeFunctionRole(CodeMemberRelationId.CRED, "commit_creds", setOf("commit_creds")),
            CodeFunctionRole(CodeMemberRelationId.CRED, "prepare_creds", setOf("prepare_creds")),
        ))

    fun forId(id: CodeMemberRelationId): CodeMemberRecipe? = when (id) {
        CodeMemberRelationId.CRED -> cred
        else -> null
    }

    fun satisfies(recipe: CodeMemberRecipe, role: String, access: CodeMemberAccess): Boolean {
        if (access.widthBytes != 8) return false
        val instruction = (access.node.instruction as? CodeInstruction.Recognized)?.value ?: return false
        val mnemonic = instruction.mnemonic()
        return when (recipe.id) {
            CodeMemberRelationId.CRED -> when (role) {
                "commit_creds" -> mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                    access.direction == AccessDirection.READ ||
                    mnemonic == Aarch64Instruction.Mnemonic.STLR &&
                    access.direction == AccessDirection.WRITE
                "prepare_creds" -> mnemonic == Aarch64Instruction.Mnemonic.LDR &&
                    access.direction == AccessDirection.READ
                else -> false
            }
            else -> false
        }
    }
}
