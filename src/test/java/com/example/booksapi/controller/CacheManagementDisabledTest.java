package com.example.booksapi.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class CacheManagementDisabledTest {
    @Autowired
    private MockMvc mockMvc;

    @Test
    void statsEndpointIsHiddenByDefault() throws Exception {
        mockMvc.perform(get("/api/cache/stats"))
                .andExpect(status().isNotFound())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/cache/stats"));
        mockMvc.perform(get("/api/cache/stats").header(CacheManagementController.TOKEN_HEADER, "anything"))
                .andExpect(status().isNotFound());
    }

    @Test
    void evictionEndpointIsHiddenByDefault() throws Exception {
        mockMvc.perform(delete("/api/cache/bookSearches").header(CacheManagementController.TOKEN_HEADER, "anything"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.errorCode").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/api/cache/bookSearches"));
    }
}
