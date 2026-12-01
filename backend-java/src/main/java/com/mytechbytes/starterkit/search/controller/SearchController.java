package com.mytechbytes.starterkit.search.controller;

import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.access.SignedIn;
import com.mytechbytes.starterkit.common.error.ApiException;
import com.mytechbytes.starterkit.search.dto.Found;
import com.mytechbytes.starterkit.search.service.SearchService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SearchController {

    private final SearchService search;

    SearchController(SearchService search) {
        this.search = search;
    }

    // What each caller finds depends on what they may see.
    @SignedIn
    @GetMapping("/api/v1/search")
    Found find(@RequestParam(required = false) String q) {
        var caller = Principal.current().orElseThrow(ApiException::unauthorized);
        return search.find(caller.userId(), q);
    }
}
