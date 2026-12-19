package dev.kizuna.meridian.lots.rules;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import dev.kizuna.meridian.config.TomlFile;
import java.util.Set;
import org.junit.Test;

public final class LotsSettingsTest {
    private static final String DEFAULT = TomlFile.resource(LotsSettings.class, LotsSettings.DEFAULT_RESOURCE);

    @Test
    public void readsDefaults() {
        LotsSettings settings = LotsSettings.defaults();
        assertTrue(settings.gift() && settings.excludedVolumes().isEmpty());
        assertEquals(168_000, settings.intervalTicks());
        assertEquals(2, settings.maxCharges());
        assertEquals(3, settings.lots());
        assertEquals(LotsSettings.Grant.LEARN, settings.grant());
    }

    @Test
    public void readsOtherChoices() {
        LotsSettings settings = LotsSettings.parse(DEFAULT.replace("lots = 3", "lots = 1")
                .replace("grant = \"learn\"", "grant = \"scroll\"")
                .replace("excluded_volumes = []", "excluded_volumes = [\"a:b\"]"));
        assertEquals(1, settings.lots());
        assertEquals(LotsSettings.Grant.SCROLL, settings.grant());
        assertEquals(Set.of("a:b"), settings.excludedVolumes());
    }

    @Test
    public void rejectsMistakes() {
        for (String broken : new String[] {DEFAULT.replace("lots = 3", "lots = 6"),
                DEFAULT.replace("\"learn\"", "\"teach\""), DEFAULT.replace("interval_days = 7", "interval_days = -1"),
                DEFAULT.replace("gift = true", "gift = 1"), DEFAULT + "\nunknown = 1\n"}) {
            assertThrows(RuntimeException.class, () -> LotsSettings.parse(broken));
        }
    }
}
