@file:OptIn(
    org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi::class,
    org.jetbrains.kotlin.ir.symbols.UnsafeDuringIrConstructionAPI::class,
)

package dev.androidbroadcast.featured.compiler

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.backend.common.extensions.IrPluginContext
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.ir.declarations.IrModuleFragment
import org.jetbrains.kotlin.ir.declarations.IrParameterKind
import org.jetbrains.kotlin.ir.expressions.IrCall
import org.jetbrains.kotlin.ir.expressions.IrConst
import org.jetbrains.kotlin.ir.expressions.IrExpression
import org.jetbrains.kotlin.ir.expressions.impl.IrBlockImpl
import org.jetbrains.kotlin.ir.expressions.impl.IrConstImpl
import org.jetbrains.kotlin.ir.types.classFqName
import org.jetbrains.kotlin.ir.util.getAnnotation
import org.jetbrains.kotlin.ir.visitors.IrElementTransformerVoid
import org.jetbrains.kotlin.ir.visitors.transformChildrenVoid
import org.jetbrains.kotlin.name.FqName

public class FeaturedRegistrar : CompilerPluginRegistrar() {
    override val pluginId: String = "dev.androidbroadcast.featured.compiler"
    override val supportsK2: Boolean = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        IrGenerationExtension.registerExtension(FoldFixedReads)
    }
}

private object FoldFixedReads : IrGenerationExtension {
    private val marker = FqName("dev.androidbroadcast.featured.FeaturedConstant")
    private val reader = FqName("dev.androidbroadcast.featured.ConfigReader")

    override fun generate(
        moduleFragment: IrModuleFragment,
        pluginContext: IrPluginContext,
    ) {
        moduleFragment.transformChildrenVoid(
            object : IrElementTransformerVoid() {
                override fun visitCall(expression: IrCall): IrExpression {
                    expression.transformChildrenVoid(this)
                    val function = expression.symbol.owner
                    val parameter = function.parameters.singleOrNull() ?: return expression
                    if (parameter.kind != IrParameterKind.ExtensionReceiver || parameter.type.classFqName != reader) return expression
                    val annotation = function.getAnnotation(marker) ?: return expression
                    val value = (annotation.arguments.singleOrNull() as? IrConst)?.value as? String ?: return expression
                    val receiver = expression.arguments.singleOrNull() ?: return expression
                    val result = expression.constant(value) ?: return expression
                    // The receiver may create a session, throw, or update application state.
                    return IrBlockImpl(expression.startOffset, expression.endOffset, expression.type, null, listOf(receiver, result))
                }
            },
        )
    }

    private fun IrCall.constant(raw: String): IrExpression? =
        when (type.classFqName?.asString()) {
            "kotlin.Boolean" -> raw.toBooleanStrictOrNull()?.let { IrConstImpl.boolean(startOffset, endOffset, type, it) }
            "kotlin.Int" -> raw.toIntOrNull()?.let { IrConstImpl.int(startOffset, endOffset, type, it) }
            "kotlin.Long" -> raw.toLongOrNull()?.let { IrConstImpl.long(startOffset, endOffset, type, it) }
            "kotlin.Double" -> raw.toDoubleOrNull()?.takeIf { it.isFinite() }?.let { IrConstImpl.double(startOffset, endOffset, type, it) }
            "kotlin.String" -> IrConstImpl.string(startOffset, endOffset, type, raw)
            else -> null
        }
}
