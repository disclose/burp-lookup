package io.disclose.burplookup;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The attribution summary is plain text: Burp 2026.11.3 showed the old HTML
 * summary as literal tags, so no markup may reach the component.
 */
class ResultsTabTest {

    private static final Gson GSON = new Gson();

    private static LookupResult parse(String json) {
        return GSON.fromJson(json, LookupResult.class);
    }

    @Test
    void summaryIsPlainTextWithRouteAndOwner() {
        LookupResult r = parse("""
            {"input":"cloudflare.com","assetType":"domain","status":"complete","hasErrors":false,
             "attribution":{"confidence":"high","organization":"Cloudflare","jurisdiction":"US"},
             "routeSummary":{"routeClass":"first_party","headline":"First-party reporting route found"}}
            """);
        String text = ResultsTab.buildAttributionText("cloudflare.com", r);
        assertEquals(" cloudflare.com · domain · status: complete\n"
                + " Route: First-party reporting route found\n"
                + " Owner: Cloudflare · US · confidence: high", text);
        assertFalse(text.contains("<"), "no markup in the summary");
        assertFalse(text.contains("&"), "no HTML entities in the summary");
    }

    @Test
    void angleBracketsInServerTextStayLiteral() {
        LookupResult r = parse("""
            {"input":"x.example","assetType":"domain","status":"partial","hasErrors":true,
             "attribution":{"organization":"A <b>B</b> & C"}}
            """);
        String text = ResultsTab.buildAttributionText("x.example", r);
        assertTrue(text.contains("results may be incomplete"));
        assertTrue(text.contains("Owner: A <b>B</b> & C"));
        assertFalse(text.contains("&amp;"));
    }

    @Test
    void noOrganization() {
        LookupResult r = parse("""
            {"input":"unknown.example","assetType":"domain","status":"complete","hasErrors":false}
            """);
        String text = ResultsTab.buildAttributionText("unknown.example", r);
        assertTrue(text.endsWith(" No organization attributed."), text);
    }
}
