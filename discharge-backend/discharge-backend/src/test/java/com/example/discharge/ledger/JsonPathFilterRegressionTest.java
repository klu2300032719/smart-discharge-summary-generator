package com.example.discharge.ledger;

import static org.junit.jupiter.api.Assertions.*;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Guards the test helper against the JsonPath filter+index pitfall that broke MySqlLedgerTest. */
class JsonPathFilterRegressionTest {

    static final String JSON = "[{\"factType\":\"DURATION\",\"status\":\"FLAGGED\",\"version\":3},"
            + "{\"factType\":\"DOSE\",\"status\":\"UNVERIFIED\",\"version\":0}]";

    @Test
    void indexAfterFilterReturnsAnEmptyListNotTheFirstElement() {
        Object pitfall = JsonPath.read(JSON, "$[?(@.factType=='DURATION')].status[0]");
        assertEquals(List.of(), pitfall);
    }

    @Test
    void onlyHelperReturnsTheMatchedValue() {
        assertEquals("FLAGGED", TestApi.<String>only(JSON, "$[?(@.factType=='DURATION')].status"));
        assertEquals(3, TestApi.<Number>only(JSON, "$[?(@.factType=='DURATION')].version").intValue());
    }

    @Test
    void onlyHelperFailsLoudlyWithoutExactlyOneMatch() {
        assertThrows(AssertionError.class, () -> TestApi.only(JSON, "$[?(@.factType=='ROUTE')].status"));
        assertThrows(AssertionError.class, () -> TestApi.only(JSON, "$[*].status"));
    }
}