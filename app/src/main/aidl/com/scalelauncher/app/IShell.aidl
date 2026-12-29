package com.scalelauncher.app;

interface IShell {
    void destroy() = 16777114;
    String run(in String[] command) = 1;
}
