package com.devcity.archfixture.sales.internal.model;

import org.springframework.web.bind.annotation.RestController;

/** Bad (controllers-in-web): a controller outside internal/web, not named *Controller. */
@RestController
public class PriceEndpoint {}
