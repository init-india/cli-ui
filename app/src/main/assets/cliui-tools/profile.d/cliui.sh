# cli-ui: phone commands first in PATH, a friendly prompt, man pages.
case ":$PATH:" in *:/usr/lib/cliui/bin:*) ;; *) PATH="/usr/lib/cliui/bin:$PATH";; esac
export PATH PAGER=less EDITOR=nano
