package dev.sonypods.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SonyModelImageCatalogTest {

    @Test
    fun parsesAllowedLeftAndRightCloudUrlsAndRejectsDisallowedHost() {
        val json = """
            [
              {
                "model_name": "WF-1000XM5",
                "model_color_id": "0x01",
                "sca_image_image_url": "https://hpc-image.data-gateway.seeds.services/main.png",
                "wp_left_image_url": "https://hpc-image.data-gateway.seeds.services/left.png",
                "wp_right_image_url": "https://evil.example.com/right.png"
              }
            ]
        """.trimIndent()
        val catalog = SonyModelImageCatalog { json }
        catalog.refresh()

        val match = catalog.resolve("WF-1000XM5", "Black", 0x01)
        assertNotNull(match)
        assertEquals("https://hpc-image.data-gateway.seeds.services/main.png", match!!.imageUrl)
        assertEquals("https://hpc-image.data-gateway.seeds.services/left.png", match.leftImageUrl)
        assertNull(match.rightImageUrl)
    }
}
