package org.iosclone.keyboard.codes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodeFinderTest {
    private fun code(expected: String, text: String) = assertEquals(text, expected, CodeFinder.find(text))
    private fun none(text: String) = assertNull(text, CodeFinder.find(text))

    @Test fun findsCodes() {
        code("482913", "Your verification code is 482913")
        code("482913", "482913 is your Google verification code.")
        code("482913", "G-482913 is your Google verification code.")
        code("482913", "Your WhatsApp code: 482-913\nDon't share this code with others")
        code("482913", "Use 482 913 as your login code")
        code("4829", "PIN: 4829")
        code("48291375", "OTP for login is 48291375. Valid till 10:45.")
        code("482913", "<#> 482913 is your OTP. Do not share. abcDEF12345")
        code("0042", "Your code is 0042.")
        code("731904", "Bank\n731904 is the OTP for your payment of Rs. 25000 on card ending 4821.")
        code("2026", "Your code is 2026")
        code("118822", "Code 118822. © 2026 Example Inc")
    }

    @Test fun otherLanguages() {
        code("482913", "Tu código de verificación es 482913")
        code("482913", "Votre code de vérification est 482913")
        code("482913", "Ihr Bestätigungscode lautet 482913")
        code("482913", "Seu código é 482913")
        code("482913", "Ваш код: 482913")
        code("482913", "Код підтвердження 482913")
        code("482913", "【アプリ】認証コード：482913")
        code("482913", "您的验证码是482913，请勿泄露")
        code("482913", "인증번호 [482913]를 입력하세요")
        code("482913", "رمز التحقق الخاص بك هو 482913")
        code("482913", "رمز التحقق: ٤٨٢٩١٣")
        code("482913", "आपका ओटीपी 482913 है")
        code("482913", "Mã xác minh của bạn là 482913")
        code("482913", "Doğrulama kodunuz: 482913")
    }

    @Test fun leavesTheRestAlone() {
        none("Meeting at 1430 in room 2045")
        none("Your order 4829137 has shipped")
        none("Shopping list for 2026")
        none("Call me on +1 555 123 4567, new code of conduct attached")
        none("Discount code SAVE20: pay $4829 today")
        none("You were charged 4829 EUR. Enter your code in the app")
        none("Barcode 482913 scanned")
        none("Your code is in the app")
        none("Card number 4829 1375 9921 0042 needs a code")
        none("")
    }

    @Test fun keptForThreeMinutesOnly() {
        CodeBox.put("482913", now = 1_000)
        assertEquals("482913", CodeBox.current(now = 100_000))
        assertNull(CodeBox.current(now = 1_000 + CodeBox.KEEP_MS))
        assertNull("gone for good", CodeBox.current(now = 2_000))
    }
}
