package com.wjh.knowledge.compilation.utils;

import com.wjh.knowledge.compilation.user.utils.PhoneUtil;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PhoneUtil 单元测试
 */
class PhoneUtilTest {

    @Test
    void testValidPhone() {
        assertTrue(PhoneUtil.isValidPhone("13812345678"));
        assertTrue(PhoneUtil.isValidPhone("15912345678"));
        assertTrue(PhoneUtil.isValidPhone("19912345678"));
        assertTrue(PhoneUtil.isValidPhone("+8613812345678"));
        assertTrue(PhoneUtil.isValidPhone("+86 13812345678"));
        assertTrue(PhoneUtil.isValidPhone("8613812345678"));
        assertTrue(PhoneUtil.isValidPhone("008613812345678"));
        assertTrue(PhoneUtil.isValidPhone("(+86)138-1234-5678"));
    }

    @Test
    void testInvalidPhone() {
        // 空值
        assertFalse(PhoneUtil.isValidPhone(null));
        assertFalse(PhoneUtil.isValidPhone(""));
        assertFalse(PhoneUtil.isValidPhone("  "));
        // 位数不对
        assertFalse(PhoneUtil.isValidPhone("1381234567"));
        assertFalse(PhoneUtil.isValidPhone("138123456789"));
        // 号段不对
        assertFalse(PhoneUtil.isValidPhone("12345678901"));
        assertFalse(PhoneUtil.isValidPhone("23812345678"));
        // 非法字符
        assertFalse(PhoneUtil.isValidPhone("1381234567a"));
        assertFalse(PhoneUtil.isValidPhone("abc"));
        // 非中国大陆区号
        assertFalse(PhoneUtil.isValidPhone("+8513812345678"));
        assertFalse(PhoneUtil.isValidPhone("+12345678901"));
    }

    @Test
    void testNormalizePhone() {
        assertEquals("13812345678", PhoneUtil.normalizePhone("+86 138-1234-5678"));
        assertEquals("13812345678", PhoneUtil.normalizePhone("13812345678"));
        assertEquals("13812345678", PhoneUtil.normalizePhone(" (+86)138 1234 5678 "));
        assertNull(PhoneUtil.normalizePhone(null));
        assertNull(PhoneUtil.normalizePhone("+8513812345678"));
    }
}
