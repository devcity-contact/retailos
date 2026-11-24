package com.devcity.archfixture.sales.internal.service;

import org.springframework.http.ResponseEntity;

/** Bad (service-has-no-http): a service returning an HTTP response. */
public class RefundService {

    public ResponseEntity<String> refund() {
        return ResponseEntity.ok("done");
    }
}
