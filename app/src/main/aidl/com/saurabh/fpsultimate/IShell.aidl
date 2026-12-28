package com.saurabh.fpsultimate;
interface IShell {
    String run(String cmd) = 1;
    void destroy() = 16777114;
}
