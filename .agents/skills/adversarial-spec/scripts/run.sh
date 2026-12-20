#!/usr/bin/env bash
set -euo pipefail
here="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
program="$here/debate.py"
if [[ "${1:-}" == "--telegram-bot" ]]; then
    program="$here/telegram_bot.py"
    shift
fi
export PYTHONDONTWRITEBYTECODE=1
if [[ "$program" == "$here/telegram_bot.py" ]]; then
    exec python3 "$program" "$@"
fi
# Local queries and diffs need only Python. Avoid downloads in a fresh checkout.
case "${1:-}" in
    providers|focus-areas|personas|profiles|sessions|diff|--help|-h)
        if command -v python3 >/dev/null 2>&1 && python3 -c 'import sys; sys.exit(sys.version_info < (3, 10))'; then
            exec python3 "$program" "$@"
        fi
        ;;
esac
env_python="$HOME/.local/share/adversarial-spec/venv/bin/python"
if [[ -x "$env_python" ]] && "$env_python" -c 'from importlib.metadata import version; assert version("litellm") == "1.80.13"' 2>/dev/null; then
    exec "$env_python" "$program" "$@"
fi
if command -v uv >/dev/null 2>&1; then
    # Managed workspaces can mount the default user cache read-only.
    if [[ -z "${UV_CACHE_DIR:-}" && ! -w "${XDG_CACHE_HOME:-$HOME/.cache}" && ! -w "$HOME" ]]; then
        export UV_NO_CACHE=1
    fi
    exec uv run --no-project --with-requirements "$here/../requirements.txt" --python '>=3.10' -- python "$program" "$@"
fi
if command -v python3 >/dev/null 2>&1 && python3 -c 'from importlib.metadata import version; assert version("litellm") == "1.80.13"' 2>/dev/null; then
    exec python3 "$program" "$@"
fi
printf '%s\n' 'Install uv or provide Python 3.10+ with the LiteLLM version in requirements.txt.' >&2
exit 2
