# Documentation Folder Rules

Read [README.md](README.md) before any other work under `docs/`.

## Scope

Document system design and behavior, including the internal details needed to understand formats, state lifecycles, relationships, authority, security, and compatibility. Exclude code walkthroughs and incidental implementation structure, such as class locations and source line numbers.

Keep authoring and agent procedures in `AGENTS.md`, outside product documentation.

## Ownership and exact detail

Give each fact one primary owner as defined in [README.md](README.md).
Update the owning page when the fact changes. When merging pages,
move unique facts to their owners before deleting duplicates.

Other pages may summarize the interface their readers need and link to
the owner. Keep detailed rules, catalogues, algorithms and values on
the owning page.

Do not link product documentation to source-code files or line numbers.

Keep implementation tuning defaults, bounds, UI steps, and clamp formulas in code or an existing implementation reference. Do not reproduce these tuning values in topic or configuration pages. Link to an existing documentation reference when needed.

Preserve exact facts that define behavior, including protocol IDs, grammar tokens, numeric sentinels, permission requirements, ordering, and relationship invariants.

The client and server configuration pages own their complete filenames, keys, formats, legal enum values and selectors, meanings, useful examples, relationships, locality, authority, and references. Keep configuration grammar examples and their literal tokens in those pages.

## Writing style

Answer the reader's question without assuming they have read the PR.

- In a contract, explain what happens and under what conditions.
- In architecture pages, show how the parts interact. In decision
  records, explain why the project chose a design.
- In references, use tables to compare cases. Use numbered steps for
  ordered actions. In navigation, direct readers to the relevant page.
- In verification pages, describe what the test observes. A test that
  reads a row's value can verify the data. A claim about what appeared
  on screen needs rendering evidence.

### Sentence structure

Give each sentence one main point. Keep a condition with its result.
Avoid semicolons in prose. If two clauses answer different questions,
give each its own sentence. Use *if*, *when* or *because* to show how
related ideas fit together. Preserve punctuation in code, literals and
quotations.

When several words modify one noun, check whether the reader can tell
who does what. Turn hidden actions into verbs. Use established terms
consistently and preserve exact UI labels and identifiers.

In an overview, expand “per-target HUD presentation selection and winner
projection” into a sentence such as “For each target, the HUD chooses a
primary marker and decides which information to show.”

### What to keep

State the usual behavior first. Keep a negative when it rules out a
plausible mistake or states a guarantee readers rely on. For example,
“A default display reference alone never triggers a content receipt”
distinguishes a display default from a player's selection.

Read the paragraph in context. What would the reader lose if you cut
this sentence? Remove repeated exclusions, empty assurances and editing
notes. Mention unaffected behavior only to resolve a likely ambiguity
or state a requirement. Preserve rationale, exceptions, evidence and links.

Respect the requested scope. Keep the author's wording where it already
conveys their intent. In external drafts, give recipients the context
they need to act.

### Information density and repetition

Review the paragraph and section as a whole after rewriting
individual sentences. Splitting a long sentence can leave the
same repetition and unnecessary detail in place.

State a shared rule once before or after a table. Describe
exceptions in the relevant rows.

Give each table row one lookup purpose. Split a row when its
contents answer several independent questions.

When a rule has several independent conditions or outcomes,
consider a list or a decision table. Keep each condition close
to its consequence.

Use examples to explain difficult behavior. Remove surrounding
explanations that the example already makes clear.

### Semantic review

After simplifying a behavioral contract, compare the result
with the original requirements and relevant implementation.

Check whether the rewrite changed any condition, exception,
ordering requirement or guarantee.

Pay particular attention to words such as "always", "only",
"every", "never", "first" and "immediately". Verify that each
applies to all cases covered by the statement.

## Visual explanations and formatting

Choose the format that makes the subject easiest to understand.
Markdown is the default document format. Use richer formatting
when it helps readers understand a relationship, compare cases,
follow a process or recognize a visual result.

- Use prose for behavior, constraints and rationale.
- Use tables for comparisons, mappings and configuration references.
- Use numbered lists for ordered procedures.
- Use Mermaid for branching logic, state transitions, data flow
  and interactions between components.
- Use embedded HTML when Markdown cannot adequately express the
  structure, such as tables with merged cells or optional examples
  inside collapsible sections.
- Use screenshots for actual UI appearance and rendering results.
- Use SVG when spatial or geometric relationships benefit from
  a precise illustration.

### Visual clarity

Give each diagram a clear purpose. Keep labels short and show only
the relationships needed to answer the reader's question.

Use the surrounding text to explain assumptions, conditions and
exceptions that a diagram cannot communicate clearly. Avoid
repeating the entire diagram in prose.

Keep essential behavior and requirements visible. Reserve collapsed
sections for supplementary material.

Use established terminology consistently across diagrams and prose.
Preserve the ownership rules in README.md when adding visual
explanations.

### Compatibility and maintenance

Prefer GitHub-supported Markdown and Mermaid syntax. Keep embedded
HTML simple. Avoid scripts, custom styling and layout tricks that
depend on a particular renderer.

Prefer Markdown syntax for links and image references so repository
tools can check them.

Provide meaningful alternative text for informative images. Ensure
that essential distinctions remain understandable without color.

Inspect rendered output whenever adding or substantially changing
a visual. Check readability, clipping, overlapping labels and
consistency with the documented behavior.

If rendering cannot be verified, prefer a simpler representation
and report the verification limitation.

## When to update

Update the owning document when its subject changes or existing information is incorrect, missing, or unclear. A code fix alone does not require changing an already accurate behavioral contract.

Keep fix narratives and incidental history out of behavioral contracts.
Omit *now*, *no longer* and *currently* when they only signal a past fix.
Decision records may include relevant context and decision status.

Put the commands, results, skipped checks and manual observations for
this change in the change report. A rerun alone needs no documentation
update.

Follow the [verification guide](testing/verification/README.md) for
coverage, gaps and manual scenarios. Replace outdated entries in place.
Carry forward any distinct failure condition, untested case or difference
in inputs that still affects coverage.

Assess test changes separately under [D0007: No meaningless tests](decisions/D0007-no-meaningless-tests.md).

## Agent roles

Subagents may edit `docs/` only when explicitly authorized to edit documentation and assigned a task containing no code changes. Otherwise, report proposed documentation changes to the main agent.

The main agent decides what to change and makes the edits or delegates
a documentation-only task. Use `README.md` and these rules to resolve
routine questions. Ask the user when uncertainty about behavior,
document authority or task scope prevents a correct edit.

After editing, the main agent should send the documentation diff and
revision to a style reviewer such as `doc-style-checker-standard`.
For large changes, group related sections by reader task. Include
the owning rule, examples and relevant verification notes together.

The reviewer reads each changed passage in context, quotes the unclear
wording and describes the likely misunderstanding. The reviewer suggests
an edit that preserves the conditions and guarantees. When two documents
disagree, the review should cite both passages.

The main agent verifies changed behavior against the implementation
and checks coverage claims against the actual assertions. For a claim
that combines conditions, check that the same case exercised them
together. The main agent shares relevant observations when available
and resolves specific questions. A style verdict covers only the assigned documentation.

## Explaining documentation

When explaining implemented behavior, consult the owning documentation and relevant code when available. Include an in-game example or scenario when it clarifies the behavior.
