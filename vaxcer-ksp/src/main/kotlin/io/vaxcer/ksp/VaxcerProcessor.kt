package io.vaxcer.ksp

import com.google.devtools.ksp.getConstructors
import com.google.devtools.ksp.getDeclaredFunctions
import com.google.devtools.ksp.isPrivate
import com.google.devtools.ksp.isProtected
import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.KSPLogger
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.processing.SymbolProcessorEnvironment
import com.google.devtools.ksp.processing.SymbolProcessorProvider
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFile
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.KSValueParameter
import com.google.devtools.ksp.symbol.Modifier
import com.google.devtools.ksp.symbol.Variance

public class VaxcerProcessorProvider : SymbolProcessorProvider {
    override fun create(environment: SymbolProcessorEnvironment): SymbolProcessor =
        VaxcerProcessor(environment.codeGenerator, environment.logger, environment.options)
}

/**
 * 모듈의 `@Component` 계열 클래스(메타 어노테이션 포함)를 찾아 생성자를 직접 호출하는 Vaxel 정의를 만든다.
 * 규칙은 런타임의 리플렉션 경로(ReflectiveVaxels)와 같다. 생성 코드로 표현하기 어려운 클래스는
 * 그 클래스만 리플렉션 경로로 넘긴다.
 */
internal class VaxcerProcessor(
    private val codeGenerator: CodeGenerator,
    private val logger: KSPLogger,
    private val options: Map<String, String>,
) : SymbolProcessor {
    private var done = false

    override fun process(resolver: Resolver): List<KSAnnotated> {
        if (done) return emptyList()
        done = true
        val files = resolver.getAllFiles().toList()
        val classes = files.flatMap { file -> file.declarations.flatMap(::withNested) }.filterIsInstance<KSClassDeclaration>()
        generateHandlers(classes, files)
        val components = classes
            .filter(::isConcreteComponent)
            .sortedBy { it.qualifiedName!!.asString() }
        val clientInterfaces = classes
            .filter { it.classKind == ClassKind.INTERFACE && it.annotation(HTTP_CLIENT) != null }
            .sortedBy { it.qualifiedName!!.asString() }
        generateNativeMetadata(classes, components, clientInterfaces, files)
        if (components.isEmpty() && clientInterfaces.isEmpty()) return emptyList()

        val rendered = components.map { component ->
            try {
                render(component)
            } catch (e: Fallback) {
                logger.info("vaxcer-ksp: ${component.qualifiedName!!.asString()} 는 리플렉션으로 만듭니다 (${e.message})", component)
                fallback(component)
            }
        }
        if (errors > 0) return emptyList()
        write(components, rendered, clientInterfaces, files)
        return emptyList()
    }

    private var errors = 0

    private fun error(message: String, at: KSAnnotated) {
        errors++
        logger.error("vaxcer-ksp: $message", at)
    }

    /** 생성 코드로 표현할 수 없을 때 던진다. 그 클래스는 리플렉션 경로를 쓴다. */
    private class Fallback(message: String) : Exception(message)

    // ---------------- 대상 찾기 ----------------

    private fun withNested(declaration: KSDeclaration): Sequence<KSDeclaration> =
        if (declaration is KSClassDeclaration) {
            sequenceOf(declaration) + declaration.declarations
                .filterIsInstance<KSClassDeclaration>()
                .filter { Modifier.INNER !in it.modifiers }
                .flatMap(::withNested)
        } else {
            emptySequence()
        }

    private fun isConcreteComponent(type: KSClassDeclaration): Boolean {
        if (type.classKind != ClassKind.CLASS && type.classKind != ClassKind.OBJECT) return false
        if (Modifier.ABSTRACT in type.modifiers || Modifier.SEALED in type.modifiers) return false
        if (Modifier.INNER in type.modifiers) return false
        return type.annotations.any { isComponentAnnotation(it.declarationOrNull(), HashSet()) }
    }

    private fun isComponentAnnotation(type: KSClassDeclaration?, seen: MutableSet<String>): Boolean {
        val name = type?.qualifiedName?.asString() ?: return false
        if (name == COMPONENT) return true
        if (!seen.add(name) || name.startsWith("kotlin.") || name.startsWith("java.")) return false
        return type.annotations.any { isComponentAnnotation(it.declarationOrNull(), seen) }
    }

    private fun KSAnnotation.declarationOrNull(): KSClassDeclaration? = annotationType.resolve().declaration as? KSClassDeclaration

    private fun KSAnnotated.annotation(qualifiedName: String): KSAnnotation? =
        annotations.firstOrNull { it.declarationOrNull()?.qualifiedName?.asString() == qualifiedName }

    private fun KSAnnotation.argument(name: String): Any? =
        arguments.firstOrNull { it.name?.asString() == name }?.value
            ?: defaultArguments.firstOrNull { it.name?.asString() == name }?.value

    // ---------------- 렌더링 ----------------

    private fun fallback(type: KSClassDeclaration): String =
        "GeneratedComponent(${str(type.packageName.asString())}, ${str(type.qualifiedName!!.asString())}) { ctx -> ctx.reflective(${str(binaryName(type))}) }"

    private fun render(type: KSClassDeclaration): String {
        checkAccessible(type)
        val qualified = type.qualifiedName!!.asString()
        val ref = reference(type)
        val name = componentName(type) ?: type.simpleName.asString().replaceFirstChar { it.lowercase() }
        val primary = type.annotation(PRIMARY) != null
        val conditions = conditions(type)

        val properties = type.annotation(CONFIGURATION_PROPERTIES)
        val main = when {
            properties != null -> {
                val prefix = properties.argument("prefix") as String
                "VaxelDefinition(${str(name)}, $ref::class, primary = $primary, source = ${str(qualified)}) { ctx.properties(${str(prefix)}, $ref::class, ${str(name)}) }"
            }
            type.classKind == ClassKind.OBJECT ->
                "VaxelDefinition(${str(name)}, $ref::class, primary = $primary, source = ${str(qualified)}) { $ref }"
            else -> {
                val constructor = type.primaryConstructor ?: type.getConstructors().singleOrNull()
                    ?: throw Fallback("생성자가 여러 개")
                if (constructor.isPrivate() || constructor.isProtected()) throw Fallback("생성자가 private")
                val owner = "$qualified 의 생성자 파라미터"
                val arguments = constructor.parameters.joinToString(", ") { argument(it, owner) }
                "VaxelDefinition(${str(name)}, $ref::class, primary = $primary, source = ${str(qualified)}) { r -> $ref($arguments) }"
            }
        }

        val factories = if (type.annotation(CONFIGURATION) != null) {
            type.getAllFunctions().mapNotNull { function ->
                function.annotation(VAXEL)?.let { factoryMethod(type, name, function, it) }
            }.toList()
        } else {
            emptyList()
        }

        val body = buildString {
            append("buildList {\n")
            append("                add($main)\n")
            for ((methodConditions, definition) in factories) {
                if (methodConditions == "true") {
                    append("                add($definition)\n")
                } else {
                    append("                if ($methodConditions) add($definition)\n")
                }
            }
            append("            }")
        }
        val guarded = if (conditions == "true") body else "if (!($conditions)) emptyList() else $body"
        return "GeneratedComponent(${str(type.packageName.asString())}, ${str(qualified)}) { ctx ->\n            $guarded\n        }"
    }

    /** 조건 + 정의 코드. 잘못된 팩토리 메서드는 컴파일 오류. */
    private fun factoryMethod(
        config: KSClassDeclaration,
        configName: String,
        function: KSFunctionDeclaration,
        annotation: KSAnnotation,
    ): Pair<String, String>? {
        val source = "${config.qualifiedName!!.asString()}.${function.simpleName.asString()}()"
        if (Modifier.SUSPEND in function.modifiers) {
            error("$source: 팩토리 메서드는 suspend 일 수 없습니다", function)
            return null
        }
        val returnType = function.returnType?.resolve() ?: throw Fallback("$source 의 반환 타입을 알 수 없음")
        if (returnType.isMarkedNullable) {
            error("$source: 팩토리 메서드는 nullable 타입을 반환할 수 없습니다", function)
            return null
        }
        if (function.isPrivate() || function.isProtected()) throw Fallback("$source 가 private")
        val name = (annotation.argument("name") as? String).orEmpty().ifBlank { function.simpleName.asString() }
        val primary = function.annotation(PRIMARY) != null
        val owner = "$source 의 파라미터"
        val arguments = function.parameters.joinToString(", ") { argument(it, owner) }
        val configRef = reference(config)
        val configExpr = if (config.classKind == ClassKind.OBJECT) configRef else
            "ctx.vaxel(r, $configRef::class, ${str(configName)}, null, ${str(source)})"
        val definition = "VaxelDefinition(${str(name)}, ${classLiteral(returnType, source)}, primary = $primary, source = ${str(source)}) { r -> " +
            "$configExpr.${escape(function.simpleName.asString())}($arguments) }"
        return conditions(function) to definition
    }

    private fun argument(parameter: KSValueParameter, owner: String): String {
        val name = parameter.name?.asString() ?: throw Fallback("이름 없는 파라미터")
        if (parameter.hasDefault) throw Fallback("파라미터 '$name' 에 기본값이 있음")
        if (parameter.isVararg) throw Fallback("vararg 파라미터")
        val type = parameter.type.resolve()
        val description = "$owner '$name: ${typeName(type)}'"

        parameter.annotation(VALUE)?.let { value ->
            val expression = value.argument("expression") as String
            val rendered = renderType(type)
            return "ctx.value(${str(expression)}, typeOf<$rendered>(), ${str(description)}) as $rendered"
        }
        val qualifier = (parameter.annotation(QUALIFIER)?.argument("value") as? String)?.let(::str) ?: "null"
        val declaration = actual(type)
        val classifier = declaration.qualifiedName?.asString()
        if (classifier in COLLECTIONS) {
            val element = type.arguments.singleOrNull()?.type?.resolve() ?: throw Fallback("컬렉션 원소 타입을 알 수 없음")
            return "ctx.vaxels(r, ${classLiteral(element, description)}, $qualifier, ${str(description)})"
        }
        val call = if (type.isMarkedNullable) "vaxelOrNull" else "vaxel"
        return "ctx.$call(r, ${classLiteral(type, description)}, $qualifier, ${str(name)}, ${str(description)})"
    }

    private fun conditions(annotated: KSAnnotated): String {
        val parts = mutableListOf<String>()
        annotated.annotation(PROFILE)?.let { profile ->
            @Suppress("UNCHECKED_CAST")
            val values = (profile.argument("value") as? List<String>).orEmpty()
            parts += "ctx.profile(${values.joinToString(", ") { str(it) }})"
        }
        annotated.annotation(CONDITIONAL_ON_PROPERTY)?.let { condition ->
            val name = condition.argument("name") as String
            val having = condition.argument("havingValue") as? String ?: ""
            val matchIfMissing = condition.argument("matchIfMissing") as? Boolean ?: false
            parts += "ctx.property(${str(name)}, ${str(having)}, $matchIfMissing)"
        }
        return if (parts.isEmpty()) "true" else parts.joinToString(" && ")
    }

    private fun componentName(type: KSClassDeclaration): String? {
        for (annotation in type.annotations) {
            if (!isComponentAnnotation(annotation.declarationOrNull(), HashSet())) continue
            val name = annotation.argument("name") as? String
            if (!name.isNullOrBlank()) return name
        }
        return null
    }

    // ---------------- 타입 ----------------

    private fun checkAccessible(type: KSClassDeclaration) {
        var current: KSDeclaration? = type
        while (current != null) {
            if (current.isPrivate() || current.isProtected()) throw Fallback("${current.simpleName.asString()} 가 private")
            current = current.parentDeclaration
        }
    }

    private fun actual(type: KSType): KSDeclaration {
        var declaration = type.declaration
        while (declaration is KSTypeAlias) declaration = declaration.type.resolve().declaration
        return declaration
    }

    private fun classLiteral(type: KSType, where: String): String {
        val declaration = actual(type)
        if (declaration is KSTypeParameter) throw Fallback("$where: 타입 변수")
        val classDeclaration = declaration as? KSClassDeclaration ?: throw Fallback("$where: 타입을 알 수 없음")
        return "${reference(classDeclaration)}::class"
    }

    private fun renderType(type: KSType): String {
        val declaration = actual(type)
        if (declaration is KSTypeParameter) throw Fallback("타입 변수")
        val base = reference(declaration as? KSClassDeclaration ?: throw Fallback("타입을 알 수 없음"))
        val args = if (type.arguments.isEmpty()) "" else type.arguments.joinToString(", ", "<", ">") { argument ->
            when (argument.variance) {
                Variance.STAR -> "*"
                Variance.COVARIANT -> "out " + renderType(argument.type!!.resolve())
                Variance.CONTRAVARIANT -> "in " + renderType(argument.type!!.resolve())
                else -> renderType(argument.type!!.resolve())
            }
        }
        return base + args + if (type.isMarkedNullable) "?" else ""
    }

    private fun typeName(type: KSType): String = runCatching { renderType(type) }.getOrElse { type.toString() }

    /** 코드에서 쓰는 이름: 패키지와 클래스 이름을 이어 붙이고 키워드는 백틱으로 감싼다. */
    private fun reference(type: KSClassDeclaration): String {
        val packageName = type.packageName.asString()
        val qualified = type.qualifiedName!!.asString()
        val relative = if (packageName.isEmpty()) qualified else qualified.removePrefix("$packageName.")
        return (packageName.split('.').filter { it.isNotEmpty() } + relative.split('.')).joinToString(".") { escape(it) }
    }

    /** Class.forName 이름: 중첩 클래스는 `$`. */
    private fun binaryName(type: KSClassDeclaration): String {
        val packageName = type.packageName.asString()
        val relative = type.qualifiedName!!.asString().removePrefix(if (packageName.isEmpty()) "" else "$packageName.")
        val nested = relative.replace('.', '$')
        return if (packageName.isEmpty()) nested else "$packageName.$nested"
    }

    private fun escape(name: String): String = if (name in KEYWORDS || !name.all { it.isLetterOrDigit() || it == '_' }) "`$name`" else name

    private fun str(value: String): String = buildString {
        append('"')
        for (c in value) {
            when (c) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> append("\\$")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(c)
            }
        }
        append('"')
    }

    // ---------------- 핸들러 호출 코드 ----------------

    /**
     * 매핑 어노테이션이나 @ExceptionHandler 가 붙은 함수를 직접 부르는 코드를 만든다.
     * 키는 런타임의 GeneratedInvokers.key 와 같은 형식: `바이너리클래스이름#함수(파라미터,이름)`.
     */
    private fun generateHandlers(classes: List<KSClassDeclaration>, files: List<KSFile>) {
        val entries = LinkedHashMap<String, String?>() // 키 -> 코드, 겹치면 null
        for (type in classes.sortedBy { it.qualifiedName!!.asString() }) {
            if (type.classKind != ClassKind.CLASS && type.classKind != ClassKind.OBJECT) continue
            if (Modifier.ABSTRACT in type.modifiers || Modifier.INNER in type.modifiers) continue
            val handlers = type.getAllFunctions().filter { function -> HANDLER_ANNOTATIONS.any { function.annotation(it) != null } }.toList()
            if (handlers.isEmpty()) continue
            if (runCatching { checkAccessible(type) }.isFailure || type.typeParameters.isNotEmpty()) continue
            for (function in handlers) {
                val parameterNames = function.parameters.map { it.name?.asString() ?: "_" }
                val key = "${binaryName(type)}#${function.simpleName.asString()}(${parameterNames.joinToString(",")})"
                val code = try {
                    invoker(type, function)
                } catch (e: Fallback) {
                    logger.info("vaxcer-ksp: $key 는 리플렉션으로 부릅니다 (${e.message})", function)
                    null
                }
                entries[key] = if (key in entries) null else code
            }
        }
        val rendered = entries.filterValues { it != null }
        if (rendered.isEmpty()) return

        val className = "VaxcerHandlers_" + (options["vaxcer.module"]
            ?: (commonPackage(classes.map { it.packageName.asString() }).replace('.', '_').ifEmpty { "root" } + "_" +
                Integer.toHexString(rendered.keys.joinToString().hashCode()))).filter { it.isLetterOrDigit() || it == '_' }
        val dependencies = Dependencies(aggregating = true, *files.toTypedArray())
        codeGenerator.createNewFile(dependencies, GENERATED_PACKAGE, className).bufferedWriter().use { out ->
            out.write("// vaxcer-ksp 가 만든 파일. 수정하지 마세요.\n")
            out.write("@file:Suppress(\"UNCHECKED_CAST\", \"RemoveRedundantQualifierName\", \"RedundantVisibilityModifier\", \"unused\", \"USELESS_CAST\")\n\n")
            out.write("package $GENERATED_PACKAGE\n\n")
            out.write("import io.vaxcer.web.mvc.GeneratedInvoker\n")
            out.write("import io.vaxcer.web.mvc.GeneratedInvokerRegistry\n\n")
            out.write("public class $className : GeneratedInvokerRegistry {\n")
            out.write("    override val invokers: Map<String, GeneratedInvoker> = mapOf(\n")
            rendered.forEach { (key, code) -> out.write("        ${str(key)} to $code,\n") }
            out.write("    )\n}\n")
        }
        codeGenerator.createNewFileByPath(dependencies, "META-INF/services/$INVOKER_REGISTRY", "").bufferedWriter().use {
            it.write("$GENERATED_PACKAGE.$className\n")
        }
        logger.info("vaxcer-ksp: 핸들러 호출 코드 ${rendered.size}개를 $GENERATED_PACKAGE.$className 에 만들었습니다")
    }

    private fun invoker(type: KSClassDeclaration, function: KSFunctionDeclaration): String {
        if (function.isPrivate() || function.isProtected()) throw Fallback("private 함수")
        if (function.typeParameters.isNotEmpty()) throw Fallback("타입 변수가 있는 함수")
        if (function.extensionReceiver != null) throw Fallback("확장 함수")
        val parameters = function.parameters
        if (parameters.any { it.isVararg }) throw Fallback("vararg 파라미터")
        val defaults = parameters.indices.filter { parameters[it].hasDefault }
        if (defaults.size > MAX_DEFAULTS) throw Fallback("기본값 파라미터가 ${defaults.size}개")

        val casts = parameters.mapIndexed { index, parameter -> "args[$index] as ${renderType(parameter.type.resolve())}" }
        val names = parameters.map { escape(it.name!!.asString()) }
        val receiver = if (type.classKind == ClassKind.OBJECT) reference(type) else "(target as ${reference(type)})"
        val call = "$receiver.${escape(function.simpleName.asString())}"

        if (defaults.isEmpty()) return "GeneratedInvoker { target, args -> $call(${casts.joinToString(", ")}) }"

        // 기본값 파라미터마다 값이 없으면(Missing) 인자에서 빼는 분기를 만든다. 이름 있는 인자로 부른다.
        val mask = defaults.mapIndexed { bit, index -> "(if (args[$index] === $MISSING) ${1 shl bit} else 0)" }.joinToString(" or ")
        val branches = (0 until (1 shl defaults.size)).joinToString("\n") { value ->
            val skipped = defaults.filterIndexed { bit, _ -> value and (1 shl bit) != 0 }.toSet()
            val arguments = parameters.indices.filter { it !in skipped }.joinToString(", ") { "${names[it]} = ${casts[it]}" }
            "                    $value -> $call($arguments)"
        }
        return "GeneratedInvoker { target, args ->\n                when ($mask) {\n$branches\n                    else -> error(\"unreachable\")\n                }\n            }"
    }

    // ---------------- 네이티브 이미지 메타데이터 ----------------

    /**
     * GraalVM native image 가 리플렉션으로 다룰 앱 클래스를 `META-INF/native-image/.../reachability-metadata.json` 에 적는다.
     * 컴포넌트, 컨트롤러, 설정 클래스, 핸들러와 `@HttpClient` 시그니처에 나오는 타입(재귀, 프로퍼티와 타입 인자 포함)과
     * `@HttpClient` 프록시. 프레임워크와 JDK, Kotlin 타입은 각자 jar 의 메타데이터가 맡는다.
     */
    private fun generateNativeMetadata(
        classes: List<KSClassDeclaration>,
        components: List<KSClassDeclaration>,
        interfaces: List<KSClassDeclaration>,
        files: List<KSFile>,
    ) {
        val types = LinkedHashSet<String>()
        val seen = HashSet<String>()
        fun visit(type: KSType?) {
            if (type == null || type.isError) return
            type.arguments.forEach { visit(it.type?.resolve()) }
            val declaration = actual(type) as? KSClassDeclaration ?: return
            visitClass(declaration, types, seen, ::visit)
        }
        components.forEach { visitClass(it, types, seen, ::visit) }
        for (type in classes) {
            val handlers = type.getAllFunctions().filter { function -> HANDLER_ANNOTATIONS.any { function.annotation(it) != null } }.toList()
            if (handlers.isEmpty() && type !in interfaces) continue
            visitClass(type, types, seen, ::visit)
            val functions = if (type in interfaces) type.getAllFunctions().filter { Modifier.ABSTRACT in it.modifiers || it.isAbstract } else handlers.asSequence()
            for (function in functions) {
                function.parameters.forEach { visit(it.type.resolve()) }
                visit(function.returnType?.resolve())
            }
        }
        if (types.isEmpty() && interfaces.isEmpty()) return

        val entries = types.map { name ->
            """    {"type": ${json(name)}, "allDeclaredConstructors": true, "allPublicConstructors": true, "allDeclaredMethods": true, "allPublicMethods": true, "allDeclaredFields": true, "allPublicFields": true}"""
        } + interfaces.map { """    {"type": {"proxy": [${json(binaryName(it))}]}}""" }
        val moduleId = (options["vaxcer.module"] ?: (commonPackage(classes.map { it.packageName.asString() }).ifEmpty { "root" }))
            .filter { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' }
        val dependencies = Dependencies(aggregating = true, *files.toTypedArray())
        codeGenerator.createNewFileByPath(dependencies, "META-INF/native-image/io.vaxcer.generated/$moduleId/reachability-metadata", "json")
            .bufferedWriter().use { out ->
                out.write("{\n  \"reflection\": [\n")
                out.write(entries.joinToString(",\n"))
                out.write("\n  ]\n}\n")
            }
        logger.info("vaxcer-ksp: 네이티브 이미지 메타데이터에 타입 ${types.size}개, 프록시 ${interfaces.size}개를 적었습니다")
    }

    private fun visitClass(declaration: KSClassDeclaration, types: MutableSet<String>, seen: MutableSet<String>, visit: (KSType?) -> Unit) {
        val qualified = declaration.qualifiedName?.asString() ?: return
        if (!seen.add(qualified)) return
        if (NATIVE_SKIP_PREFIXES.any { qualified.startsWith(it) }) return
        if (declaration.classKind == ClassKind.ANNOTATION_CLASS) return
        types += binaryName(declaration)
        // 팩토리 메서드가 만드는 타입
        declaration.getDeclaredFunctions().filter { it.annotation(VAXEL) != null }.forEach { visit(it.returnType?.resolve()) }
        // 프로퍼티 타입(Jackson, 설정 바인딩)과 봉인 클래스 하위 타입, 동반 객체
        declaration.getAllProperties().forEach { visit(it.type.resolve()) }
        declaration.primaryConstructor?.parameters?.forEach { visit(it.type.resolve()) }
        declaration.getSealedSubclasses().forEach { visitClass(it, types, seen, visit) }
        declaration.declarations.filterIsInstance<KSClassDeclaration>().filter { it.isCompanionObject }.forEach { visitClass(it, types, seen, visit) }
    }

    private fun json(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    // ---------------- 파일 쓰기 ----------------

    private fun write(components: List<KSClassDeclaration>, rendered: List<String>, interfaces: List<KSClassDeclaration>, files: List<KSFile>) {
        val declarations = components.ifEmpty { interfaces }
        val moduleId = options["vaxcer.module"]
            ?: commonPackage(declarations.map { it.packageName.asString() }).replace('.', '_').ifEmpty { "root" } +
            "_" + Integer.toHexString(declarations.joinToString { it.qualifiedName!!.asString() }.hashCode())
        val className = "VaxcerVaxels_" + moduleId.filter { it.isLetterOrDigit() || it == '_' }
        val dependencies = Dependencies(aggregating = true, *files.toTypedArray())

        codeGenerator.createNewFile(dependencies, GENERATED_PACKAGE, className).bufferedWriter().use { out ->
            out.write("// vaxcer-ksp 가 만든 파일. 수정하지 마세요.\n")
            out.write("@file:Suppress(\"UNCHECKED_CAST\", \"RemoveRedundantQualifierName\", \"RedundantVisibilityModifier\", \"unused\")\n\n")
            out.write("package $GENERATED_PACKAGE\n\n")
            out.write("import io.vaxcer.core.container.VaxelDefinition\n")
            out.write("import io.vaxcer.core.container.GeneratedVaxelRegistry\n")
            out.write("import io.vaxcer.core.container.GeneratedComponent\n")
            out.write("import kotlin.reflect.typeOf\n\n")
            out.write("public class $className : GeneratedVaxelRegistry {\n")
            out.write("    override val components: List<GeneratedComponent> = listOf(\n")
            rendered.forEach { out.write("        $it,\n") }
            out.write("    )\n")
            if (interfaces.isNotEmpty()) {
                out.write("    override val interfaces: List<String> = listOf(\n")
                interfaces.forEach { out.write("        ${str(binaryName(it))},\n") }
                out.write("    )\n")
            }
            out.write("}\n")
        }
        codeGenerator.createNewFileByPath(dependencies, "META-INF/services/$REGISTRY", "").bufferedWriter().use {
            it.write("$GENERATED_PACKAGE.$className\n")
        }
        logger.info("vaxcer-ksp: Vaxel 정의 ${components.size}개를 $GENERATED_PACKAGE.$className 에 만들었습니다")
    }

    private fun commonPackage(packages: List<String>): String {
        val split = packages.map { it.split('.') }
        val first = split.first()
        var length = 0
        while (length < first.size && split.all { it.size > length && it[length] == first[length] }) length++
        return first.take(length).joinToString(".")
    }

    private companion object {
        const val GENERATED_PACKAGE = "io.vaxcer.generated"
        const val REGISTRY = "io.vaxcer.core.container.GeneratedVaxelRegistry"
        const val INVOKER_REGISTRY = "io.vaxcer.web.mvc.GeneratedInvokerRegistry"
        const val MISSING = "io.vaxcer.web.mvc.ArgumentBinder.Missing"
        const val MAX_DEFAULTS = 3
        val HANDLER_ANNOTATIONS = listOf(
            "io.vaxcer.web.annotation.GetMapping", "io.vaxcer.web.annotation.PostMapping", "io.vaxcer.web.annotation.PutMapping",
            "io.vaxcer.web.annotation.PatchMapping", "io.vaxcer.web.annotation.DeleteMapping", "io.vaxcer.web.annotation.RequestMapping",
            "io.vaxcer.web.annotation.ExceptionHandler",
        )
        const val HTTP_CLIENT = "io.vaxcer.web.client.HttpClient"
        val NATIVE_SKIP_PREFIXES = listOf("kotlin.", "kotlinx.", "java.", "javax.", "jakarta.", "io.vaxcer.web.", "io.vaxcer.core.", "io.vaxcer.data.", "io.vaxcer.redis.", "tools.jackson.", "com.fasterxml.")
        const val COMPONENT = "io.vaxcer.core.Component"
        const val CONFIGURATION = "io.vaxcer.core.Configuration"
        const val CONFIGURATION_PROPERTIES = "io.vaxcer.core.ConfigurationProperties"
        const val VAXEL = "io.vaxcer.core.Vaxel"
        const val PRIMARY = "io.vaxcer.core.Primary"
        const val QUALIFIER = "io.vaxcer.core.Qualifier"
        const val VALUE = "io.vaxcer.core.Value"
        const val PROFILE = "io.vaxcer.core.Profile"
        const val CONDITIONAL_ON_PROPERTY = "io.vaxcer.core.ConditionalOnProperty"
        val COLLECTIONS = setOf("kotlin.collections.List", "kotlin.collections.Collection", "kotlin.collections.Iterable")
        val KEYWORDS = setOf(
            "as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in", "interface", "is",
            "null", "object", "package", "return", "super", "this", "throw", "true", "try", "typealias", "typeof",
            "val", "var", "when", "while",
        )
    }
}
