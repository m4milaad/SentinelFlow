package io.sentinelflow.geo;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/ratelimit/geographic")
@ConditionalOnProperty("ratelimiter.geographic.enabled")
@Tag(name = "Geographic Rate Limiting", description = "Limits for callers from some countries")
public class CountryRuleController {

    /** @param geoLocation where a caller with these headers and this address is */
    public record Detection(String sourceIP, Map<String, String> detectedHeaders, CallerLocation geoLocation,
                            int applicableRules, List<String> ruleNames) {
        public Detection {
            detectedHeaders = Map.copyOf(detectedHeaders);
            ruleNames = List.copyOf(ruleNames);
        }
    }

    private final CountryRuleService rules;

    public CountryRuleController(CountryRuleService rules) {
        this.rules = rules;
    }

    @GetMapping("/rules")
    @Operation(summary = "List all country rules", description = "The rule that wins comes first")
    public List<CountryRule> list() {
        return rules.list();
    }

    @PostMapping("/rules")
    @Operation(summary = "Add a country rule", description = "A rule with the same id is replaced")
    public String add(@RequestBody CountryRule rule) {
        rules.add(rule);
        return "Geographic rule added successfully";
    }

    @DeleteMapping("/rules/{ruleId}")
    @Operation(summary = "Delete a country rule")
    public ResponseEntity<String> remove(@PathVariable("ruleId") String ruleId) {
        return rules.remove(ruleId) ? ResponseEntity.ok("Geographic rule removed successfully")
            : ResponseEntity.notFound().build();
    }

    @GetMapping("/detect")
    @Operation(summary = "Show which country this request is from, and which rules cover it")
    public Detection detect(HttpServletRequest request,
                            @RequestParam(name = "sourceIP", required = false) String sourceIP) {
        String address = sourceIP != null ? sourceIP : request.getRemoteAddr();
        Map<String, String> headers = new LinkedHashMap<>();
        for (String name : CallerLocation.HEADERS) {
            String value = request.getHeader(name);
            if (value != null && !value.isBlank()) {
                headers.put(name, value.trim());
            }
        }
        CallerLocation location = CountryRuleService.locate(null, headers::get, address);
        List<String> names = rules.rulesFor(location).stream()
            .map(rule -> rule.name() == null ? rule.id() : rule.name()).toList();
        return new Detection(address, headers, location, names.size(), names);
    }

    @GetMapping("/stats")
    @Operation(summary = "Count the rules")
    public Map<String, Integer> stats() {
        return Map.of("totalRules", rules.list().size());
    }

    @PostMapping("/cache/clear")
    @Operation(summary = "Does nothing, there is no cache any more", deprecated = true)
    public String clearCache() {
        return "There is no cache to clear";
    }
}
