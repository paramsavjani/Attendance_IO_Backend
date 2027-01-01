package com.attendanceio.api.application.agent

import org.springframework.ai.tool.execution.DefaultToolExecutionExceptionProcessor
import org.springframework.ai.tool.execution.ToolExecutionException
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper

/**
 * Hands a failed tool call back to the model as `{"error": "..."}` instead of the bare message.
 *
 * Our tools explain themselves by throwing (repeated call, budget used up, placements not allowed, unknown
 * student) and count on the model reading that message. Spring AI's default passes it on as plain text, but its
 * Gemini client parses every tool result as JSON, so the whole turn failed with "Failed to parse JSON".
 */
@Component
class JsonToolErrors : ToolExecutionExceptionProcessor {
    private val delegate = DefaultToolExecutionExceptionProcessor.builder().build()
    private val json = JsonMapper.builder().build()

    override fun process(exception: ToolExecutionException): String =
        json.writeValueAsString(mapOf("error" to delegate.process(exception)))
}
