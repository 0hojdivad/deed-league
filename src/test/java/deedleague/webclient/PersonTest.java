package deedleague.webclient;

import com.microsoft.playwright.Route;
import deedleague.support.UiTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** How the page shows the signed-in person. */
class PersonTest extends UiTest {

    private void showMe(String displayName, String pictureUrl) {
        String picture = pictureUrl == null ? "null" : "\"" + pictureUrl + "\"";
        String name = displayName.replace("\\", "\\\\").replace("\"", "\\\"");
        routeMe(200, "{\"id\":1,\"displayName\":\"" + name + "\",\"pictureUrl\":" + picture + "}");
        page.navigate(url("/"));
        assertOnlyState("#signed-in");
    }

    // @spec WEB-USER-001
    @Test
    void nameIsShownAsText() {
        AtomicBoolean dialog = new AtomicBoolean();
        page.onDialog(d -> {
            dialog.set(true);
            d.dismiss();
        });
        String name = "<b>Bold</b> <img src=x onerror=alert(1)>";
        showMe(name, null);
        assertThat(page.locator("#display-name")).hasText(name);
        assertEquals(0, page.locator("#display-name b, #display-name img").count(), "markup in the name was interpreted");
        assertFalse(dialog.get(), "script in the name ran");
    }

    // @spec WEB-USER-002
    @Test
    void pictureAltTextIsTheName() {
        servePictures();
        showMe("Alt Text", PICTURE_HOST + "alt.png");
        assertThat(page.locator("#picture")).hasAttribute("alt", "Alt Text");
    }

    // @spec WEB-USER-003
    @Test
    void initialsReplaceAMissingOrBrokenPicture() {
        showMe("Sam Jones", null);
        assertThat(page.locator("#initials")).isVisible();
        assertThat(page.locator("#picture")).isHidden();

        page.route(PICTURE_HOST + "**", Route::abort);
        showMe("Sam Jones", PICTURE_HOST + "broken.png");
        assertThat(page.locator("#initials")).isVisible();
        assertThat(page.locator("#initials")).hasText("SJ");
        assertThat(page.locator("#picture")).isHidden();
    }

    // @spec WEB-USER-004
    @Test
    void initialsUseWholeCharacters() {
        Map<String, String> cases = Map.of(
                "sam jones", "SJ",
                "Émile", "É",
                "  Facebook   user  ", "FU",
                "zoë anne marie", "ZA",
                "😀 kim", "😀K",
                "ñandú", "Ñ");
        cases.forEach((name, initials) -> {
            page.unroute("**/api/me");
            showMe(name, null);
            assertThat(page.locator("#initials")).hasText(initials);
        });
    }
}
