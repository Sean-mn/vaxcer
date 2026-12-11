package io.vaxcer.openapi

import kotlin.reflect.KClass

/**
 * Describes a controller method in the OpenAPI document.
 * [tags] replace the default tag, which is the controller class name.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class ApiOperation(
    val summary: String = "",
    val description: String = "",
    val tags: Array<String> = [],
)

/**
 * Documents a response of a controller method. Repeat it for each status.
 * [type] is shorthand for an `application/json` body. Use [content] for other media types or named examples.
 * Entries in [content] take precedence over the shorthand for the same media type.
 * Omit both [type] and [content] to document a response without a body.
 * A response for the method's own status replaces the one generated from the return type.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@Repeatable
@MustBeDocumented
public annotation class ApiResponse(
    val status: Int,
    val description: String = "",
    val type: KClass<*> = Unit::class,
    val headers: Array<ApiHeader> = [],
    val content: Array<ApiContent> = [],
)

/** A response header and the type of its value. */
@Target()
@Retention(AnnotationRetention.RUNTIME)
public annotation class ApiHeader(
    val name: String,
    val type: KClass<*> = String::class,
    val description: String = "",
    val required: Boolean = false,
)

/** A response media type. Omit [type] to allow any body for this media type. */
@Target()
@Retention(AnnotationRetention.RUNTIME)
public annotation class ApiContent(
    val mediaType: String,
    val type: KClass<*> = Unit::class,
    val examples: Array<ApiExample> = [],
)

/** A named example. [value] is one JSON value, including quotes for a string. */
@Target()
@Retention(AnnotationRetention.RUNTIME)
public annotation class ApiExample(
    val name: String,
    val value: String,
    val summary: String = "",
    val description: String = "",
)

/**
 * Adds a description and an example to a schema, a property, or a handler parameter.
 * [example] is converted to the schema's type when it is an integer, number, or boolean, and is a string otherwise.
 */
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY, AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD)
@Retention(AnnotationRetention.RUNTIME)
@MustBeDocumented
public annotation class Schema(
    val description: String = "",
    val example: String = "",
)
