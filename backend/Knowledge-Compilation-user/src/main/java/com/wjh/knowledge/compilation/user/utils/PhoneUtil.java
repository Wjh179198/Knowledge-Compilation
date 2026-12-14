package com.wjh.knowledge.compilation.user.utils;

import org.apache.commons.lang.StringUtils;

import java.util.regex.Pattern;

/**
 * @author wjh
 * @description 中国大陆(+86)手机号校验工具类
 * @date 2026/12/14
 */
public class PhoneUtil {

    /** 中国大陆国际区号 */
    public static final String CN_COUNTRY_CODE = "+86";

    /** 中国大陆手机号正则: 1开头, 第2位为3-9, 共11位数字 */
    private static final Pattern CN_PHONE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");

    /** 手机号中允许出现的分隔符: 空格、连字符、括号 */
    private static final Pattern SEPARATOR_PATTERN = Pattern.compile("[\\s()-]");

    private PhoneUtil() {
    }

    /**
     * 校验是否为有效的中国大陆(+86)手机号
     * 兼容以下常见输入格式:
     * 13812345678、+8613812345678、+86 138-1234-5678、
     * 8613812345678、008613812345678、(+86)13812345678
     *
     * @param phone 待校验的手机号
     * @return true-有效手机号 false-无效手机号
     */
    public static boolean isValidPhone(String phone) {
        return normalizePhone(phone) != null;
    }

    /**
     * 将手机号归一化为11位裸号(如: +86 138-1234-5678 -> 13812345678)
     * 入库、发送短信前可先调用本方法统一手机号格式
     *
     * @param phone 待归一化的手机号
     * @return 11位裸号; 手机号无效时返回null
     */
    public static String normalizePhone(String phone) {
        if (StringUtils.isBlank(phone)) {
            return null;
        }
        // 1. 去掉空格、连字符、括号等分隔符
        String cleaned = SEPARATOR_PATTERN.matcher(phone.trim()).replaceAll("");
        // 2. 剥离国际区号前缀
        if (cleaned.startsWith("+86")) {
            cleaned = cleaned.substring(3);
        } else if (cleaned.startsWith("0086")) {
            cleaned = cleaned.substring(4);
        } else if (cleaned.startsWith("86") && cleaned.length() == 13) {
            cleaned = cleaned.substring(2);
        }
        // 3. 剩余部分必须是合法的11位裸号
        return CN_PHONE_PATTERN.matcher(cleaned).matches() ? cleaned : null;
    }
}
