package com.devcity.archfixture.sales.internal.web;

import org.springframework.stereotype.Service;

/** Bad (services-in-service): a @Service outside internal/service. */
@Service
public class TotalsService {}
