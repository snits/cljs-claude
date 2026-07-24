# Agent Instructions

This project uses **kata** for issue tracking. Run `kata quickstart` for the full agent contract.

## Quick Reference

```bash
kata ready --agent                     # Find available work
kata show <ref> --agent                # View issue details
kata claim <ref>                       # Take ownership (atomic; fails if already owned)
kata comment <ref> --body "..."        # Add a comment
kata close <ref> --done --message "<scope + verification>" --commit <sha>
```

## Non-Interactive Shell Commands

**ALWAYS use non-interactive flags** with file operations to avoid hanging on confirmation prompts.

Shell commands like `cp`, `mv`, and `rm` may be aliased to include `-i` (interactive) mode on some systems, causing the agent to hang indefinitely waiting for y/n input.

**Use these forms instead:**
```bash
# Force overwrite without prompting
cp -f source dest           # NOT: cp source dest
mv -f source dest           # NOT: mv source dest
rm -f file                  # NOT: rm file

# For recursive operations
rm -rf directory            # NOT: rm -r directory
cp -rf source dest          # NOT: cp -r source dest
```

**Other commands that may prompt:**
- `scp` - use `-o BatchMode=yes` for non-interactive
- `ssh` - use `-o BatchMode=yes` to fail instead of prompting
- `apt-get` - use `-y` flag
- `brew` - use `HOMEBREW_NO_AUTO_UPDATE=1` env var

## Kata Issue Tracker

Project resolution comes from the committed `.kata.toml` (project `cljs-claude`) — kata commands run from anywhere in this tree, including worktrees, with no flags.

### Creating issues and relationships

```bash
kata create "Title" --agent                          # New issue
kata create "Subtask" --parent <ref>                 # Sub-task of <ref>
kata edit <ref> --blocked-by <other>                 # <other> must finish first
kata edit <ref> --related <other>                    # Context link, no ordering
```

### Rules

- Use kata for ALL project-level task tracking; issue refs are short_ids (e.g. `abc4`)
- Issues are open or closed — there is no in-progress status; `kata claim <ref>` signals active work
- Default to `--agent` for reads and mutations; `--json` only when scripting
- Close requires substantive prose plus typed `--evidence` (`--commit`, `--test`, `--pr`); if work is incomplete, label `needs-review` and comment what remains instead of closing

## Session Completion

**When ending a work session**, you MUST complete ALL steps below. Work is NOT complete until `git push` succeeds.

**MANDATORY WORKFLOW:**

1. **File issues for remaining work** - Create issues for anything that needs follow-up
2. **Run quality gates** (if code changed) - Tests, linters, builds
3. **Update issue status** - Close finished work, update in-progress items
4. **PUSH TO REMOTE** - This is MANDATORY:
   ```bash
   git pull --rebase
   git push
   git status  # MUST show "up to date with origin"
   ```
5. **Clean up** - Clear stashes, prune remote branches
6. **Verify** - All changes committed AND pushed
7. **Hand off** - Provide context for next session

**CRITICAL RULES:**
- Work is NOT complete until `git push` succeeds
- NEVER stop before pushing - that leaves work stranded locally
- NEVER say "ready to push when you are" - YOU must push
- If push fails, resolve and retry until it succeeds
