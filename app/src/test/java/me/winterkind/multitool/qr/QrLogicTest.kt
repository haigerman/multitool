package me.winterkind.multitool.qr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrLogicTest {
    @Test
    fun inputDetectionLikeWebApp() {
        assertEquals("https://www.winterkind.me", QrInput.encode("www.winterkind.me").value)
        assertEquals("https://beispiel.de/pfad?x=1", QrInput.encode("beispiel.de/pfad?x=1").value)
        assertEquals("mailto:david@example.org", QrInput.encode("david@example.org").value)
        assertEquals("tel:+491701234567", QrInput.encode("+49 170 1234567").value)
        assertEquals("tel:0301234567", QrInput.encode("030 / 123 45 67").value)
        assertEquals("https://x.de", QrInput.encode("https://x.de").value)          // already a URL
        assertEquals("WIFI:S:Netz;T:WPA;P:geheim;;", QrInput.encode("WIFI:S:Netz;T:WPA;P:geheim;;").value)
        assertEquals("Hallo Welt", QrInput.encode("  Hallo Welt ").value)          // plain text
        assertEquals("", QrInput.encode("   ").value)
        assertTrue(QrInput.encode("www.x.de").note.contains("Webadresse"))
    }

    @Test
    fun contrastWarnings() {
        assertNull(QrColors.warning(QrSettings()))
        assertNotNull(QrColors.warning(QrSettings(fg = 0xFFFFFFFF.toInt(), bg = 0xFF000000.toInt())))   // inverted
        assertNotNull(QrColors.warning(QrSettings(fg = 0xFFBBBBBB.toInt(), bg = 0xFFFFFFFF.toInt())))   // low contrast
        assertNotNull(QrColors.warning(QrSettings(gradient = true, fg2 = 0xFFDDDDDD.toInt())))
    }

    @Test
    fun hexParsing() {
        assertEquals(0xFF1C1F2E.toInt(), QrColors.parseHex("#1c1f2e"))
        assertEquals(0xFFAABBCC.toInt(), QrColors.parseHex("abc"))
        assertNull(QrColors.parseHex("#12"))
        assertEquals("#4338CA", QrColors.hex(0xFF4338CA.toInt()))
    }

    @Test
    fun autoErrorCorrection() {
        assertEquals(Ecl.M, QrSettings().effectiveEcl())
        assertEquals(Ecl.H, QrSettings(hasLogo = true).effectiveEcl())
        assertEquals(Ecl.L, QrSettings(hasLogo = true, ecl = Ecl.L).effectiveEcl())
    }

    @Test
    fun imageSizeMatchesOriginalAlgorithm() {
        // Square logo, 25 modules, 30 % size at H → floor(0.3·0.3·625) = 56 hidden dots
        val r = QrLayout.imageSize(100.0, 100.0, 56, 25 - 14, 10.0)
        assertEquals(7, r.hideX)          // floor(sqrt(56)) = 7, odd
        assertEquals(7, r.hideY)
        assertEquals(70.0, r.width, 0.0)
        assertEquals(70.0, r.height, 0.0)
        // Wide logo (2:1)
        val w = QrLayout.imageSize(200.0, 100.0, 56, 11, 10.0)
        assertTrue(w.hideX * w.hideY <= 56)
        assertTrue(w.width > w.height)
    }

    @Test
    fun roundedDotUsesNeighbours() {
        // isolated module → circle (two arcs), module with neighbours on both sides → square
        val lonely = DotFigures.draw(DotStyle.ROUNDED, 0.0, 0.0, 10.0) { _, _ -> false }
        assertEquals(2, lonely.cmds.count { it is Cmd.Arc })
        val middle = DotFigures.draw(DotStyle.ROUNDED, 0.0, 0.0, 10.0) { dx, _ -> dx != 0 }
        assertEquals(0, middle.cmds.count { it is Cmd.Arc })
    }

    @Test
    fun layoutGroupsAndSvg() {
        // 21×21 checker matrix
        val dark = { r: Int, c: Int -> (r + c) % 2 == 0 }
        val scene = QrLayout.build(dark, 21, QrSettings(gradient = true), 600)
        assertEquals(1 + 3 * 2, scene.groups.size)      // dots + 3 × (frame, centre)
        assertTrue(scene.groups[0].fill is Fill.Linear)
        val svg = QrSvg.render(scene, null)
        assertTrue(svg.startsWith("<svg") && svg.endsWith("</svg>"))
        assertTrue(svg.contains("linearGradient"))
        assertTrue(svg.contains("fill-rule=\"evenodd\""))
        // Circle shape adds decorative modules outside the code
        val circle = QrLayout.build(dark, 21, QrSettings(shape = QrShape.CIRCLE), 600)
        assertTrue(circle.groups[0].figures.size > scene.groups[0].figures.size)
        assertEquals(300.0, circle.background!!.first.rx, 0.0)
    }

    @Test
    fun svgArcFlags() {
        val f = DotFigures.cornerExtraRounded(0.0, 0.0, 10.0, 0.0)
        val d = QrSvg.pathData(f)
        // arc from (10,10) to (0,0) with radius 10, counter-clockwise → sweep flag 0
        assertTrue(d, d.contains("A10 10 0 0 0 0 0"))
    }
}
