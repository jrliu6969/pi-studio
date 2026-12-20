package com.jrl.util;

/** PDF 解析异常辅助：识别需要密码的加密 PDF，转为用户可读提示。 */
public final class PdfErrorUtil {

    private PdfErrorUtil() {
    }

    public static boolean isEncrypted(Throwable e) {
        Throwable cur = e;
        while (cur != null) {
            String name = cur.getClass().getSimpleName();
            String msg = cur.getMessage();
            if ((name != null && name.contains("InvalidPasswordException"))
                    || (msg != null && (msg.contains("Cannot decrypt PDF") || msg.contains("password is incorrect")))) {
                return true;
            }
            cur = cur.getCause();
        }
        return false;
    }
}