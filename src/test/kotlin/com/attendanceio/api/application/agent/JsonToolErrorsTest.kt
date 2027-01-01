package com.attendanceio.api.application.agent

import com.attendanceio.api.application.placement.PlacementAccess
import com.google.genai.Client
import com.google.genai.types.Part
import org.junit.jupiter.api.Test
import org.springframework.ai.chat.messages.AssistantMessage
import org.springframework.ai.chat.messages.Message
import org.springframework.ai.chat.messages.ToolResponseMessage
import org.springframework.ai.chat.messages.UserMessage
import org.springframework.ai.chat.model.ChatResponse
import org.springframework.ai.chat.model.Generation
import org.springframework.ai.chat.model.ToolContext
import org.springframework.ai.chat.prompt.Prompt
import org.springframework.ai.google.genai.GoogleGenAiChatModel
import org.springframework.ai.model.tool.ToolCallingChatOptions
import org.springframework.ai.model.tool.ToolCallingManager
import org.springframework.ai.tool.ToolCallback
import org.springframework.ai.tool.definition.DefaultToolDefinition
import org.springframework.ai.tool.definition.ToolDefinition
import org.springframework.ai.tool.execution.ToolExecutionException
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor
import org.springframework.ai.tool.resolution.StaticToolCallbackResolver
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A tool that throws must not take the whole turn down. The Gemini client parses each tool result as JSON when it
 * builds the next request, so this runs the real conversion on what the tool loop hands back. Nothing is sent.
 */
class JsonToolErrorsTest {
    private val gemini = GoogleGenAiChatModel.builder().genAiClient(Client.builder().apiKey("unused").build()).build()

    private fun toolResult(error: RuntimeException, processor: ToolExecutionExceptionProcessor?): ToolResponseMessage {
        val failing = object : ToolCallback {
            private val definition: ToolDefinition =
                DefaultToolDefinition.builder().name("search_placement_companies").description("d").inputSchema("{}").build()

            override fun getToolDefinition() = definition
            override fun call(toolInput: String): String = throw ToolExecutionException(definition, error)
            override fun call(toolInput: String, toolContext: ToolContext?): String = call(toolInput)
        }
        val manager = ToolCallingManager.builder()
            .toolCallbackResolver(StaticToolCallbackResolver(listOf(failing)))
            .resolutionFallbackEnabled(true)
            .apply { processor?.let { toolExecutionExceptionProcessor(it) } }
            .build()
        val call = AssistantMessage.ToolCall("call-1", "function", "search_placement_companies", "{}")
        val response = ChatResponse(listOf(Generation(AssistantMessage.builder().content("").toolCalls(listOf(call)).build())))
        return manager.executeToolCalls(Prompt(listOf(UserMessage("q")), ToolCallingChatOptions.builder().build()), response)
            .conversationHistory().filterIsInstance<ToolResponseMessage>().single()
    }

    /** Spring AI's own conversion of a message into Gemini request parts (package-private there). */
    @Suppress("UNCHECKED_CAST")
    private fun toGemini(message: Message): List<Part> =
        GoogleGenAiChatModel::class.java.getDeclaredMethod("messageToGeminiParts", Message::class.java)
            .apply { isAccessible = true }.invoke(gemini, message) as List<Part>

    @Test
    fun `every kind of tool failure reaches Gemini as a readable error`() {
        listOf(
            RepeatedToolCallException("search_placement_companies"),
            ToolBudgetExhaustedException(6),
            IllegalStateException(PlacementAccess.DENIED),
            IllegalArgumentException("No student called \"A\\B\"\nTry search_students."),
        ).forEach { error ->
            val parts = toGemini(toolResult(error, JsonToolErrors()))
            val sent = parts.single().functionResponse().get().response().get()
            assertEquals(error.message, sent["error"])
        }
    }

    @Test
    fun `the library default is what broke production`() {
        val failure = runCatching { toGemini(toolResult(IllegalStateException(PlacementAccess.DENIED), null)) }
        assertTrue("Failed to parse JSON" in failure.exceptionOrNull()?.cause?.message.orEmpty(), failure.toString())
    }
}
