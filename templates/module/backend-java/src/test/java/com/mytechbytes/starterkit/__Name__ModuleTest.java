package com.mytechbytes.starterkit;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class __Name__ModuleTest extends IntegrationTest {

    @BeforeEach
    void onlyWhereItIs() {
        needs("__name__");
    }

    @Test
    void answersThoseSignedIn() {
        assertThat(new Browser(port, ORIGIN).send("GET", "/api/v1/__name__", null).statusCode()).isEqualTo(401);
        var someone = Person.join(this, "__Name__");
        var answer = someone.browser().send("GET", "/api/v1/__name__", null);
        assertThat(answer.statusCode()).as(answer.body()).isEqualTo(200);
        assertThat(body(answer).path("module").asString()).isEqualTo("__name__");
    }
}
