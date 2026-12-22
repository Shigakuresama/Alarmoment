// The only place that talks to Claude. The key stays in the server's environment.
import Anthropic from '@anthropic-ai/sdk'

export const aiModel = 'claude-haiku-5-5'

export function anthropicModel(apiKey, options = {}) {
  // The phone waits 30 seconds, so two bounded attempts must fit inside that.
  const client = new Anthropic({ apiKey, timeout: 12_000, maxRetries: 1, ...options })
  return async ({ system, content, schema }) => {
    const response = await client.messages.create({
      model: aiModel, max_tokens: 4000, system,
      messages: [{ role: 'user', content }],
      output_config: { effort: 'low', format: { type: 'json_schema', schema } }
    })
    const usage = { input: response.usage.input_tokens, output: response.usage.output_tokens }
    if (response.stop_reason === 'refusal') return { refused: true, usage }
    const text = response.content.findLast(block => block.type === 'text')?.text
    if (response.stop_reason !== 'end_turn' || !text) throw new Error('incomplete')
    return { data: JSON.parse(text), usage }
  }
}
