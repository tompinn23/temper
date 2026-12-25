package org.yonside.testmod;

public class TestMod {

    public void onInitialize() {
        System.out.println("testmod loaded by " + getClass().getClassLoader());
    }
}
