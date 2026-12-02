// Runs inside the elevated helper process (shell uid 2000, started through Shizuku / Wireless debugging).
package dev.cliui.sys;

interface IShell {
    /** Runs `sh -c cmd`; returns "<exit code>\n<stdout+stderr>". */
    String exec(String cmd) = 1;
    void destroy() = 16777114;
}
