# AI assistant configuration: Codex, Antigravity and Junie

[AI code standards](ai-code-standards.md) · [Product design](README.md) · [Backend architecture](design/architecture.md) · [Frontend architecture](design/frontend/architecture.md)

## Purpose

This guide configures Codex, Google Antigravity and JetBrains Junie to follow the same project rules. Keep the full engineering policy in [AI code standards](ai-code-standards.md); assistant configuration should point to that document rather than copy it and drift.

These examples are configuration templates, not evidence that an assistant, MCP server or application dependency is installed. Recheck each tool's current documentation before enabling optional integrations.

## Recommended repository layout

```text
AGENTS.md                              shared rules for all three assistants
docs/ai-code-standards.md              authoritative engineering policy
docs/ai-assistant-configuration.md     this setup guide
.codex/config.toml                     optional Codex project defaults
.junie/AGENTS.md                       optional Junie-specific supplement
.junie/mcp/mcp.json                    optional shared Junie MCP declarations
.agents/rules/*.md                     optional Antigravity modular rules
```

Start with only `AGENTS.md`. Add tool-specific files when a real requirement cannot be expressed in the shared rules. Never place API keys, tokens, passwords, production URLs or private database credentials in committed configuration.

## Shared `AGENTS.md`

The repository's actual root [AGENTS.md](../AGENTS.md) now includes the approved [core-first roadmap](core-first-roadmap.md). Preserve that priority and its meaningful-backend-milestone exception to feature counts when configuring any assistant. The sample below is a supplement, not a replacement for those current instructions.

Codex discovers `AGENTS.md` from the project hierarchy. Antigravity supports `AGENTS.md` as a workspace or directory rule. Junie supports a root `AGENTS.md` and can combine it with Junie-specific project guidance.

Create this file at the repository root:

```markdown
# POS-RND assistant instructions

Read `docs/ai-code-standards.md` before changing source, tests, migrations,
configuration, API contracts or technical documentation.

Also read the affected feature requirements and matching backend/frontend design.
Shared architecture and contracts override abbreviated feature examples.

Important project status:
- Java 25/Spring Boot 4.1.1 catalog/pricing foundations are installed; core stock/checkout operations remain pending. Consult current implementation status.
- The installed stack does not imply the full design is implemented. Follow
  docs/core-first-roadmap.md for delivery order and implementation-status.md for evidence.
- Do not claim a documented feature is implemented or tested.

Mandatory safeguards:
- Preserve modular-monolith ownership; do not create duplicate stock, payment,
  receivable, payable, accounting, settings or authorization stores.
- Enforce tenant, branch, object, field and operation permissions server-side.
- Use BigDecimal and documented rounding for money and quantities.
- Preserve atomic stock/financial posting, idempotency and unknown-outcome recovery.
- Never invent tax, FBR, payroll, regulated-product or provider requirements.
- Never commit secrets, real customer data or generated credentials.
- Add proportionate tests and report the exact checks actually run.

Prefer the smallest complete change. Do not modify unrelated files, weaken tests,
or run destructive commands without explicit approval.
```

Directory-specific `AGENTS.md` files may add focused rules later, but must link back to the root policy and must not weaken its security or data-integrity constraints.

## Codex configuration

### Repository instructions

Use the root `AGENTS.md` above. Codex applies more specific instruction files while working deeper in the tree; use nested files only when backend, frontend or migration code genuinely needs additional local rules.

An optional committed `.codex/config.toml` can hold non-secret project defaults. Keep model choice, credentials and personal approval preferences user-local unless the team has explicitly standardized them.

```toml
# Optional project-scoped Codex behavior.
project_doc_max_bytes = 65536

# Keep permissions conservative. Confirm these keys against the installed Codex version.
approval_policy = "on-request"
sandbox_mode = "workspace-write"
```

User-local Codex configuration belongs in `~/.codex/config.toml`. Do not commit it. Use that file for personal model defaults, authentication, trusted MCP credentials and machine-specific paths.

## Antigravity configuration

Antigravity supports `AGENTS.md`, `GEMINI.md`, and modular `.agents/rules/*.md` workspace rules. Use the shared root `AGENTS.md`; do not add a duplicate `GEMINI.md` unless Antigravity needs genuinely different instructions.

For a focused modular rule, a file such as `.agents/rules/database.md` may contain:

```markdown
# Database changes

Follow `docs/ai-code-standards.md#database-and-migration-standards`.
Use reviewed Flyway forward migrations and PostgreSQL integration tests.
Never run a destructive migration or connect to production without explicit approval.
```

Antigravity global rules are machine-specific and belong under the user's `~/.gemini` configuration, not in this repository. Configure terminal approval, domain allowlists and credentials locally. More specific workspace or directory rules must not relax repository security requirements.

## Junie configuration

Junie can consume the root `AGENTS.md`. Add `.junie/AGENTS.md` only for Junie-specific workflow guidance:

```markdown
# Junie project supplement

Follow `../AGENTS.md` and `../docs/ai-code-standards.md`.
Use JetBrains inspections, symbol navigation and safe refactoring where available.
Keep project edits inside the repository and use the narrowest meaningful tests.
Do not rely on project hooks as an enforcement boundary.
```

Project-scoped Junie extensions include:

| Capability | Repository location | Guidance |
| --- | --- | --- |
| Guidelines | `.junie/AGENTS.md` | Supplement, do not duplicate, the root policy. |
| MCP servers | `.junie/mcp/mcp.json` | Commit declarations only when they contain no secrets. |
| Skills | `.junie/skills/<skill-name>/SKILL.md` | Use YAML frontmatter and focused reusable instructions. |
| Commands | `.junie/commands/<command-name>.md` | Keep commands safe, reviewable and project-specific. |
| Models | `.junie/models/*.json` | Add only when the team needs a shared custom profile. |

Personal Junie settings belong under `~/.junie` (on Windows, `%USERPROFILE%\.junie`). Do not commit `settings.json`, `allowlist.json`, user MCP credentials, personal skills or private model settings. Project-local hooks are ignored by default for safety and must not be treated as mandatory enforcement.

## Optional MCP configuration

Add MCP servers gradually and with least privilege. Prefer read-only development accounts. Never give an assistant unrestricted production database, repository administration, payment-provider or cloud credentials.

Example `.junie/mcp/mcp.json` structure:

```json
{
  "mcpServers": {
    "project-postgres-readonly": {
      "command": "replace-with-approved-server-command",
      "args": ["--read-only"],
      "env": {
        "DATABASE_URL": "${POS_RND_DEV_DATABASE_URL}"
      }
    }
  }
}
```

The environment variable must be supplied outside version control. Verify that the chosen MCP implementation actually supports environment substitution and read-only operation before committing the declaration.

Recommended integrations, in priority order:

1. JetBrains IDE capabilities for navigation, inspections, refactoring, tests and debugging.
2. Read-only PostgreSQL development access for schema and query-plan inspection.
3. OpenAPI validation for `design/contracts/openapi.yaml` and future generated clients.
4. Git-hosting issue, pull-request and CI status access with no merge/admin permission by default.
5. Current framework documentation lookup.
6. Security, dependency, secret and static-analysis scanners.
7. Playwright/browser automation for keyboard POS, Urdu/RTL and accessibility journeys.
8. Read-only observability access with sensitive data redacted.

## Configuration ownership and security

| Configuration | Commit? | Rule |
| --- | --- | --- |
| Root `AGENTS.md` | Yes | Shared assistant behavior; reviewed like code. |
| Tool-specific project rules | Yes, when needed | Must link to and not weaken the shared standard. |
| Non-secret MCP declaration | Optional | Pin or review the server implementation and permissions. |
| Credentials and tokens | No | Use approved local secret or environment management. |
| Personal model/preferences | No | Keep under the tool's user configuration directory. |
| Command allowlists/approvals | Normally no | Machine/user trust decisions are not portable project policy. |
| Production connection details | No | Production access requires a separate controlled process. |

Treat assistant rules and MCP declarations as supply-chain-sensitive code. Review changes, pin external components where supported, restrict network and filesystem access, and require approval for migrations, package installation, external writes and destructive commands.

## Adoption checklist

1. Add and review the root `AGENTS.md` from this guide.
2. Open a fresh session in each assistant and confirm it reports the project status accurately.
3. Ask each assistant to identify the owning module and relevant design before a harmless test task.
4. Confirm it does not claim the documented Spring/React system is already implemented.
5. Add one optional integration at a time using development-only, least-privilege access.
6. Test approval prompts and denial behavior before allowing writes or external actions.
7. Re-review assistant configuration whenever tool versions, architecture or security policy changes.

Tool configuration improves consistency but is not a security boundary. CI checks, code review, database permissions and runtime authorization remain authoritative.
