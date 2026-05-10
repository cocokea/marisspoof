package me.maris.marisspoof.config;

public record ModKeyDefinition(String translationKey, String label, boolean alert, boolean punish, ModCheckMethod method) {
    public ModKeyDefinition(String translationKey, String label, boolean alert, ModCheckMethod method) {
        this(translationKey, label, alert, false, method);
    }
}
