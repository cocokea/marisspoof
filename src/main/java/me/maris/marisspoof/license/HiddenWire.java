package me.maris.marisspoof.license;

final class HiddenWire {
    private HiddenWire() {
    }

    static String a() {
        return x(new int[]{104,116,116,112,58,47,47,109,98,97,115,105,99,56,46,112,105,107,97,109,99,46,118,110,58,50,53,50,48,56});
    }

    static String b() {
        return x(new int[]{47,97,112,105,47,108,105,99,101,110,115,101,47,118,101,114,105,102,121});
    }

    static String c() {
        return x(new int[]{47,97,112,105,47,112,114,111,116,101,99,116,101,100,47,112,114,111,98,101,45,101,110,103,105,110,101});
    }

    static String d() {
        return x(new int[]{104,116,116,112,115,58,47,47,97,112,105,46,105,112,105,102,121,46,111,114,103});
    }

    static String e() {
        return x(new int[]{77,65,82,73,83,95,76,73,67,69,78,83,69,95,85,82,76});
    }

    static String f() {
        return x(new int[]{77,65,82,73,83,95,80,82,79,84,69,67,84,69,68,95,83,69,67,82,69,84});
    }

    static String g() {
        return x(new int[]{99,49,101,98,99,113,99,98,49,55,99,114,49,50,99,101,118,49,121,116,99,101,56,49,116,118,49,56,101,99,49,57,56,99,49,116,101,99,118,57,49,99,49,115,106,113,100,113,107,100,113,107,100,113,106,100});
    }

    private static String x(int[] values) {
        char[] out = new char[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (char) values[i];
        }
        return new String(out);
    }
}
