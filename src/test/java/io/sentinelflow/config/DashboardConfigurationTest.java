package io.sentinelflow.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class DashboardConfigurationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void knowsEveryPageOfTheDashboard() throws Exception {
        String app = Files.readString(Path.of("examples/web-dashboard/src/App.tsx"));
        var pages = Pattern.compile("^ {2}\"(/[^\"]*)\": \\w+,$", Pattern.MULTILINE).matcher(app).results()
            .map(match -> match.group(1)).toList();
        assertEquals(DashboardConfiguration.PAGES, pages);
    }

    @Test
    void pagesArePublicButNothingElseIs() throws Exception {
        for (String page : DashboardConfiguration.PAGES) {
            mockMvc.perform(get(page)).andExpect(status().isOk()).andExpect(forwardedUrl("/index.html"));
        }
        mockMvc.perform(get("/index.html")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("no-store")))
            .andExpect(header().string("Content-Security-Policy", containsString("default-src 'self'")));
        mockMvc.perform(get("/assets/app-1.js")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", containsString("immutable")));
        mockMvc.perform(get("/application.properties")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/assets/%2e%2e/application.properties")).andExpect(status().is4xxClientError());
        mockMvc.perform(post("/configuration")).andExpect(status().isUnauthorized());
    }
}
