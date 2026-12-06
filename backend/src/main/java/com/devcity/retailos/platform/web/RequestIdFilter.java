package com.devcity.retailos.platform.web;

import com.devcity.retailos.platform.id.Ids;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Filter 2 of the request pipeline (../Doc/security.html#request-pipeline): gives the request an
 * id, from {@code X-Request-Id} or a new UUIDv7, and returns it in the response. CORE-08 adds the
 * trace and the log fields.
 */
public class RequestIdFilter extends OncePerRequestFilter {

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String sent = request.getHeader(RequestIds.HEADER);
    String id = RequestIds.isAcceptable(sent) ? sent : Ids.newId().toString();
    request.setAttribute(RequestIds.ATTRIBUTE, id);
    response.setHeader(RequestIds.HEADER, id);
    chain.doFilter(request, response);
  }

  /** Runs for error pages too, so their response carries the same id. */
  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  /** The server cleared the response for its error page: set the header again. */
  @Override
  protected void doFilterNestedErrorDispatch(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    String id = RequestIds.of(request);
    if (id != null) {
      response.setHeader(RequestIds.HEADER, id);
    }
    chain.doFilter(request, response);
  }
}
