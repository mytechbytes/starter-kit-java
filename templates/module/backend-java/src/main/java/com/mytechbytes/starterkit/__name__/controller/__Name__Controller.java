package com.mytechbytes.starterkit.__name__.controller;

import com.mytechbytes.starterkit.__name__.dto.__Name__Greeting;
import com.mytechbytes.starterkit.common.access.SignedIn;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class __Name__Controller {

    @SignedIn
    @GetMapping("/api/v1/__name__")
    __Name__Greeting greet() {
        return new __Name__Greeting("__name__");
    }
}
