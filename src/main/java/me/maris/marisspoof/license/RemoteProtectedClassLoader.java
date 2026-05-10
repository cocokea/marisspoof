package me.maris.marisspoof.license;

final class RemoteProtectedClassLoader extends ClassLoader {
    RemoteProtectedClassLoader(ClassLoader parent) {
        super(parent);
    }

    Class<?> define(String className, byte[] bytecode) {
        return defineClass(className, bytecode, 0, bytecode.length);
    }
}
