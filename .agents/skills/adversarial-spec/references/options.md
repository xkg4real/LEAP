# Optional provider and CLI reference

Adapted from the supplied adversarial-spec guide (MIT). Use the review workflow and data handling rules in [SKILL.md](../SKILL.md). Run examples from the repository root. External calls require an approved destination and input.

## Supported Providers

| Provider   | API Key Env Var        | Example Models                              |
|------------|------------------------|---------------------------------------------|
| OpenAI     | `OPENAI_API_KEY`       | `gpt-5.2`, `gpt-4o`, `gpt-4-turbo`, `o1`    |
| Anthropic  | `ANTHROPIC_API_KEY`    | `claude-sonnet-4-20250514`, `claude-opus-4-20250514`  |
| Google     | `GEMINI_API_KEY`       | `gemini/gemini-2.0-flash`, `gemini/gemini-pro` |
| xAI        | `XAI_API_KEY`          | `xai/grok-3`, `xai/grok-beta`               |
| Mistral    | `MISTRAL_API_KEY`      | `mistral/mistral-large`, `mistral/codestral`|
| Groq       | `GROQ_API_KEY`         | `groq/llama-3.3-70b-versatile`              |
| OpenRouter | `OPENROUTER_API_KEY`   | `openrouter/openai/gpt-4o`, `openrouter/anthropic/claude-3.5-sonnet` |
| Deepseek   | `DEEPSEEK_API_KEY`     | `deepseek/deepseek-chat`                    |
| Zhipu      | `ZHIPUAI_API_KEY`      | `zhipu/glm-4`, `zhipu/glm-4-plus`           |
| Codex CLI  | (ChatGPT subscription) | `codex/gpt-5.2-codex`, `codex/gpt-5.1-codex-max` |
| Gemini CLI | (Google account)       | `gemini-cli/gemini-3-pro-preview`, `gemini-cli/gemini-3-flash-preview` |

**Codex CLI Setup:**
- Install: `npm install -g @openai/codex && codex login`
- Reasoning effort: `--codex-reasoning` (low, medium, high, xhigh)
- Web search: `--codex-search` (enables web search for current information)

**Gemini CLI Setup:**
- Install: `npm install -g @google/gemini-cli && gemini auth`
- Models: `gemini-3-pro-preview`, `gemini-3-flash-preview`
- No API key needed - uses Google account authentication

Run `bash .agents/skills/adversarial-spec/scripts/run.sh providers` to see which keys are set. Model names are examples. Verify provider access before use.

## AWS Bedrock Support

For enterprise users who need to route all model calls through AWS Bedrock (e.g., for security compliance or inference gateway requirements), the plugin supports Bedrock as an alternative to direct API keys.

**For Bedrock reviews, use only the enabled Bedrock models and the critique command.**

### Bedrock Setup

To enable Bedrock mode, use these CLI commands (only when the user requests Bedrock setup):

```bash
# Enable Bedrock mode with a region
bash .agents/skills/adversarial-spec/scripts/run.sh bedrock enable --region us-east-1

# Add models that are enabled in your Bedrock account
bash .agents/skills/adversarial-spec/scripts/run.sh bedrock add-model claude-3-sonnet
bash .agents/skills/adversarial-spec/scripts/run.sh bedrock add-model claude-3-haiku

# Check current configuration
bash .agents/skills/adversarial-spec/scripts/run.sh bedrock status

# Disable Bedrock mode (revert to direct API keys)
bash .agents/skills/adversarial-spec/scripts/run.sh bedrock disable
```

### Bedrock Model Names

Users can specify models using friendly names (e.g., `claude-3-sonnet`), which are automatically mapped to Bedrock model IDs. Built-in mappings include:

- `claude-3-sonnet`, `claude-3-haiku`, `claude-3-opus`, `claude-3.5-sonnet`
- `llama-3-8b`, `llama-3-70b`, `llama-3.1-70b`, `llama-3.1-405b`
- `mistral-7b`, `mistral-large`, `mixtral-8x7b`
- `cohere-command`, `cohere-command-r`, `cohere-command-r-plus`

Run `bash .agents/skills/adversarial-spec/scripts/run.sh bedrock list-models` to see all mappings.

### Bedrock Configuration Location

Configuration is stored at `~/.claude/adversarial-spec/config.json`:

```json
{
  "bedrock": {
    "enabled": true,
    "region": "us-east-1",
    "available_models": ["claude-3-sonnet", "claude-3-haiku"],
    "custom_aliases": {}
  }
}
```

### Bedrock Error Handling

If a Bedrock model fails (e.g., not enabled in your account), the debate continues with the remaining models. Clear error messages indicate which models failed and why.

## Document Types

Ask the user which type of document they want to produce:

### PRD (Product Requirements Document)

Business and product-focused document for stakeholders, PMs, and designers.

**Structure:**
- Executive Summary
- Problem Statement / Opportunity
- Target Users / Personas
- User Stories / Use Cases
- Functional Requirements
- Non-Functional Requirements
- Success Metrics / KPIs
- Scope (In/Out)
- Dependencies
- Risks and Mitigations
- Timeline / Milestones (optional)

**Critique Criteria:**
1. Clear problem definition with evidence
2. Well-defined user personas with real pain points
3. User stories follow proper format (As a... I want... So that...)
4. Measurable success criteria
5. Explicit scope boundaries
6. Realistic risk assessment
7. No technical implementation details (that's for tech spec)

### Technical Specification / Architecture Document

Engineering-focused document for developers and architects.

**Structure:**
- Overview / Context
- Goals and Non-Goals
- System Architecture
- Component Design
- API Design (endpoints, request/response schemas)
- Data Models / Database Schema
- Infrastructure Requirements
- Security Considerations
- Error Handling Strategy
- Performance Requirements / SLAs
- Observability (logging, metrics, alerting)
- Testing Strategy
- Deployment Strategy
- Migration Plan (if applicable)
- Open Questions / Future Considerations

**Critique Criteria:**
1. Clear architectural decisions with rationale
2. Complete API contracts (not just endpoints, but full schemas)
3. Data model handles all identified use cases
4. Security threats identified and mitigated
5. Error scenarios enumerated with handling strategy
6. Performance targets are specific and measurable
7. Deployment is repeatable and reversible
8. No ambiguity an engineer would need to resolve

## Telegram Integration (Optional)

Enable real-time notifications and human-in-the-loop feedback. Only active with `--telegram` flag.

### Setup

1. Message @BotFather on Telegram, send `/newbot`, follow prompts
2. Copy the bot token
3. Run setup:
   ```bash
   bash .agents/skills/adversarial-spec/scripts/run.sh --telegram-bot setup
   ```
4. Message your bot, then run setup again to get chat ID
5. Set environment variables:
   ```bash
   export TELEGRAM_BOT_TOKEN="your-token"
   export TELEGRAM_CHAT_ID="your-chat-id"
   ```

### Usage

```bash
bash .agents/skills/adversarial-spec/scripts/run.sh critique --models gpt-4o --doc-type tech --telegram <<'SPEC_EOF'
<document here>
SPEC_EOF
```

After each round:
- Bot sends summary to Telegram
- 60 seconds to reply with feedback (configurable via `--poll-timeout`)
- Reply incorporated into next round
- No reply = auto-continue

## Advanced Features

### Critique Focus Modes

Direct models to prioritize specific concerns using `--focus`:

```bash
bash .agents/skills/adversarial-spec/scripts/run.sh critique --models gpt-4o --focus security --doc-type tech <<'SPEC_EOF'
<spec here>
SPEC_EOF
```

**Available focus areas:**
- `security` - Authentication, authorization, input validation, encryption, vulnerabilities
- `scalability` - Horizontal scaling, sharding, caching, load balancing, capacity planning
- `performance` - Latency targets, throughput, query optimization, memory usage
- `ux` - User journeys, error states, accessibility, mobile experience
- `reliability` - Failure modes, circuit breakers, retries, disaster recovery
- `cost` - Infrastructure costs, resource efficiency, build vs buy

Run `bash .agents/skills/adversarial-spec/scripts/run.sh focus-areas` to see all options.

### Model Personas

Have models critique from specific professional perspectives using `--persona`:

```bash
bash .agents/skills/adversarial-spec/scripts/run.sh critique --models gpt-4o --persona "security-engineer" --doc-type tech <<'SPEC_EOF'
<spec here>
SPEC_EOF
```

**Available personas:**
- `security-engineer` - Thinks like an attacker, paranoid about edge cases
- `oncall-engineer` - Cares about observability, error messages, debugging at 3am
- `junior-developer` - Flags ambiguity and tribal knowledge assumptions
- `qa-engineer` - Identifies missing test scenarios and acceptance criteria
- `site-reliability` - Focuses on deployment, monitoring, incident response
- `product-manager` - Focuses on user value and success metrics
- `data-engineer` - Focuses on data models and ETL implications
- `mobile-developer` - API design from mobile perspective
- `accessibility-specialist` - WCAG compliance, screen reader support
- `legal-compliance` - GDPR, CCPA, regulatory requirements

Run `bash .agents/skills/adversarial-spec/scripts/run.sh personas` to see all options.

Custom personas also work: `--persona "fintech compliance officer"`

### Context Injection

Include existing documents as context for the critique using `--context`:

```bash
bash .agents/skills/adversarial-spec/scripts/run.sh critique --models gpt-4o --context ./existing-api.md --context ./schema.sql --doc-type tech <<'SPEC_EOF'
<spec here>
SPEC_EOF
```

Use cases:
- Include existing API documentation that the new spec must integrate with
- Include database schemas the spec must work with
- Include design documents or prior specs for consistency
- Include compliance requirements documents

### Session Persistence and Resume

Long debates can crash or need to pause. Named sessions save state automatically:

```bash
# Start a named session
bash .agents/skills/adversarial-spec/scripts/run.sh critique --models gpt-4o --session my-feature-spec --doc-type tech <<'SPEC_EOF'
<spec here>
SPEC_EOF

# Resume where you left off (no stdin needed)
bash .agents/skills/adversarial-spec/scripts/run.sh critique --resume my-feature-spec

# List all sessions
bash .agents/skills/adversarial-spec/scripts/run.sh sessions
```

Sessions save:
- Current spec state
- Round number
- All configuration (models, focus, persona, preserve-intent)
- History of previous rounds

Sessions are stored in `~/.config/adversarial-spec/sessions/`.

### Auto-Checkpointing

When using sessions, each round's spec is saved to `.adversarial-spec-checkpoints/` in the current directory:

```
.adversarial-spec-checkpoints/
├── my-feature-spec-round-1.md
├── my-feature-spec-round-2.md
└── my-feature-spec-round-3.md
```

Use these to rollback if a revision makes things worse.

### Retry on API Failure

API calls automatically retry with exponential backoff (1s, 2s) for up to 3 attempts. If a model times out or rate-limits, you'll see:

```
Warning: gpt-4o failed (attempt 1/3): rate limit exceeded. Retrying in 1.0s...
```

If all retries fail, the error is reported and other models continue.

### Response Validation

If a model provides critique but doesn't include proper `[SPEC]` tags, a warning is displayed:

```
Warning: gpt-4o provided critique but no [SPEC] tags found. Response may be malformed.
```

This catches cases where models forget to format their revised spec correctly.

### Preserve Intent Mode

Convergence can collapse toward lowest-common-denominator interpretations, sanding off novel design choices. The `--preserve-intent` flag makes removals expensive:

```bash
bash .agents/skills/adversarial-spec/scripts/run.sh critique --models gpt-4o --preserve-intent --doc-type tech <<'SPEC_EOF'
<spec here>
SPEC_EOF
```

When enabled, models must:

1. **Quote exactly** what they want to remove or substantially change
2. **Justify the harm** - not just "unnecessary" but what concrete problem it causes
3. **Distinguish error from preference**:
   - ERRORS: Factually wrong, contradictory, or technically broken (remove/fix)
   - RISKS: Security holes, scalability issues, missing error handling (flag)
   - PREFERENCES: Different style, structure, or approach (DO NOT remove)
4. **Ask before removing** unusual but functional choices

This shifts the default from "sand off anything unusual" to "add protective detail while preserving distinctive choices."

**Use when:**
- Your spec contains intentional unconventional choices
- You want models to challenge your ideas, not homogenize them
- Previous rounds removed things you wanted to keep
- You're refining an existing spec that represents deliberate decisions

Can be combined with other flags: `--preserve-intent --focus security`

### Cost Tracking

Every critique round displays token usage and estimated cost:

```
=== Cost Summary ===
Total tokens: 12,543 in / 3,221 out
Total cost: $0.0847

By model:
  gpt-4o: $0.0523 (8,234 in / 2,100 out)
  gemini/gemini-2.0-flash: $0.0324 (4,309 in / 1,121 out)
```

Cost is also included in JSON output and Telegram notifications.

### Saved Profiles

Save frequently used configurations as profiles:

**Create a profile:**
```bash
bash .agents/skills/adversarial-spec/scripts/run.sh save-profile strict-security --models gpt-4o,gemini/gemini-2.0-flash --focus security --doc-type tech
```

**Use a profile:**
```bash
bash .agents/skills/adversarial-spec/scripts/run.sh critique --profile strict-security <<'SPEC_EOF'
<spec here>
SPEC_EOF
```

**List profiles:**
```bash
bash .agents/skills/adversarial-spec/scripts/run.sh profiles
```

Profiles are stored in `~/.config/adversarial-spec/profiles/`.

Profile settings can be overridden by explicit flags.

### Diff Between Rounds

Generate a unified diff between spec versions:

```bash
bash .agents/skills/adversarial-spec/scripts/run.sh diff --previous round1.md --current round2.md
```

Use this to see exactly what changed between rounds. Helpful for:
- Understanding what feedback was incorporated
- Reviewing changes before accepting
- Documenting the evolution of the spec

### Export to Task List

Extract actionable tasks from a finalized spec:

```bash
cat spec-output.md | bash .agents/skills/adversarial-spec/scripts/run.sh export-tasks --models gpt-4o --doc-type prd
```

Output includes:
- Title
- Type (user-story, task, spike, bug)
- Priority (high, medium, low)
- Description
- Acceptance criteria

Use `--json` for structured output suitable for importing into issue trackers:

```bash
cat spec-output.md | bash .agents/skills/adversarial-spec/scripts/run.sh export-tasks --models gpt-4o --doc-type prd --json > tasks.json
```

## Script Reference

```bash
# Core commands
bash .agents/skills/adversarial-spec/scripts/run.sh critique --models MODEL_LIST --doc-type TYPE [OPTIONS] < spec.md
bash .agents/skills/adversarial-spec/scripts/run.sh critique --resume SESSION_ID
bash .agents/skills/adversarial-spec/scripts/run.sh diff --previous OLD.md --current NEW.md
bash .agents/skills/adversarial-spec/scripts/run.sh export-tasks --models MODEL --doc-type TYPE [--json] < spec.md

# Info commands
bash .agents/skills/adversarial-spec/scripts/run.sh providers      # List supported providers and API key status
bash .agents/skills/adversarial-spec/scripts/run.sh focus-areas    # List available focus areas
bash .agents/skills/adversarial-spec/scripts/run.sh personas       # List available personas
bash .agents/skills/adversarial-spec/scripts/run.sh profiles       # List saved profiles
bash .agents/skills/adversarial-spec/scripts/run.sh sessions       # List saved sessions

# Profile management
bash .agents/skills/adversarial-spec/scripts/run.sh save-profile NAME --models ... [--focus ...] [--persona ...]

# Telegram
bash .agents/skills/adversarial-spec/scripts/run.sh send-final --models MODEL_LIST --doc-type TYPE --rounds N < spec.md
```

**Critique options:**
- `--models, -m` - Comma-separated model list (auto-detects from available API keys if not specified)
- `--doc-type, -d` - Document type: prd or tech (default: tech)
- `--round, -r` - Current round number (default: 1)
- `--focus, -f` - Focus area for critique
- `--persona` - Professional persona for critique
- `--context, -c` - Context file (can be used multiple times)
- `--profile` - Load settings from saved profile
- `--preserve-intent` - Require explicit justification for any removal
- `--session, -s` - Session ID for persistence and checkpointing
- `--resume` - Resume a previous session by ID
- `--press, -p` - Anti-laziness check for early agreement
- `--telegram, -t` - Enable Telegram notifications
- `--poll-timeout` - Telegram reply timeout in seconds (default: 60)
- `--json, -j` - Output as JSON
- `--codex-search` - Enable web search for Codex CLI models (allows researching current info)
