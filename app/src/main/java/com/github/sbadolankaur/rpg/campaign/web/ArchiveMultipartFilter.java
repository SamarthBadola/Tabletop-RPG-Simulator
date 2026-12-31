package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignImports;
import com.github.sbadolankaur.rpg.campaign.application.CampaignPackUpgrades;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.platform.account.AccountSettings;
import com.github.sbadolankaur.rpg.platform.security.AppUserPrincipal;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.regex.Pattern;
import org.apache.catalina.core.ApplicationPart;
import org.apache.tomcat.util.http.fileupload.FileUpload;
import org.apache.tomcat.util.http.fileupload.FileUploadException;
import org.apache.tomcat.util.http.fileupload.UploadContext;
import org.apache.tomcat.util.http.fileupload.disk.DiskFileItem;
import org.apache.tomcat.util.http.fileupload.disk.DiskFileItemFactory;
import org.apache.tomcat.util.http.fileupload.impl.FileUploadIOException;
import org.apache.tomcat.util.http.fileupload.impl.SizeException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ViewResolver;

public final class ArchiveMultipartFilter extends OncePerRequestFilter {
  static final String ARCHIVE_PATH = ArchiveMultipartFilter.class.getName() + ".archive";
  private static final Pattern PACK =
      Pattern.compile(
          "/campaigns/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})/packs");
  private static final int FIELD_BYTES = 1024;
  private static final int FORM_OVERHEAD = 16 * 1024;
  private final AccountSettings accounts;
  private final Campaigns campaigns;
  private final CampaignPackUpgrades packs;
  private final ObjectProvider<HandlerExceptionResolver> errors;
  private final ObjectProvider<ViewResolver> views;
  private final Semaphore receiving = new Semaphore(1);
  private final AccessDeniedHandlerImpl defaultDenial = new AccessDeniedHandlerImpl();

  public ArchiveMultipartFilter(
      AccountSettings accounts,
      Campaigns campaigns,
      CampaignPackUpgrades packs,
      ObjectProvider<HandlerExceptionResolver> errors,
      ObjectProvider<ViewResolver> views) {
    this.accounts = accounts;
    this.campaigns = campaigns;
    this.packs = packs;
    this.errors = errors;
    this.views = views;
  }

  static String path(HttpServletRequest request) {
    return request.getRequestURI().substring(request.getContextPath().length());
  }

  static boolean archiveRoute(HttpServletRequest request) {
    String path = path(request);
    return "/imports".equals(path) || PACK.matcher(path).matches();
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    if (!"POST".equals(request.getMethod())
        || !archiveRoute(request)
        || org.springframework.web.util.WebUtils.getNativeRequest(
                request, MultipartHttpServletRequest.class)
            != null
        || request.getContentType() == null) return true;
    try {
      return !MediaType.MULTIPART_FORM_DATA.includes(
          MediaType.parseMediaType(request.getContentType()));
    } catch (IllegalArgumentException invalid) {
      return true;
    }
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    boolean acquired = false;
    var files = new ArrayList<DiskFileItem>();
    try {
      CampaignRequestPolicy.checkOrigin(request);
      var authentication = SecurityContextHolder.getContext().getAuthentication();
      if (authentication == null
          || !(authentication.getPrincipal() instanceof AppUserPrincipal principal))
        throw new CampaignException(Code.CSRF_INVALID);
      var current =
          accounts
              .currentPrincipal(principal)
              .orElseThrow(() -> new CampaignException(Code.CSRF_INVALID));
      if (current.mustChangePassword()) {
        response.setStatus(HttpServletResponse.SC_SEE_OTHER);
        response.setHeader("Location", request.getContextPath() + "/account");
        return;
      }
      var route = PACK.matcher(path(request));
      boolean pack = route.matches();
      if (pack) campaigns.requireDm(UUID.fromString(route.group(1)), current.getId());
      long maximum = pack ? packs.maximumUpload() : CampaignImports.MAX_BYTES;
      if (request.getContentLengthLong() > maximum + FORM_OVERHEAD) throw size();
      acquired = receiving.tryAcquire();
      if (!acquired) throw new CampaignException(Code.RATE_LIMITED, 1);
      ArchiveRequest multipart;
      try {
        multipart = parse(request, maximum, pack, files);
      } catch (
          org.apache.tomcat.util.http.fileupload.MultipartStream.MalformedStreamException
              malformed) {
        throw invalid();
      }
      chain.doFilter(multipart, response);
    } catch (CampaignException failure) {
      render(request, response, failure);
    } catch (SizeException failure) {
      render(request, response, size());
    } catch (FileUploadIOException failure) {
      render(request, response, failure.getCause() instanceof SizeException ? size() : invalid());
    } catch (FileUploadException failure) {
      render(request, response, invalid());
    } finally {
      for (var file : files) file.delete();
      if (acquired) receiving.release();
    }
  }

  private static ArchiveRequest parse(
      HttpServletRequest request, long maximum, boolean pack, ArrayList<DiskFileItem> files)
      throws FileUploadException, IOException {
    File directory =
        ((File) request.getServletContext().getAttribute(jakarta.servlet.ServletContext.TEMPDIR));
    var factory = new DiskFileItemFactory(0, directory);
    var parser = new FileUpload();
    parser.setHeaderEncoding(StandardCharsets.UTF_8.name());
    parser.setSizeMax(maximum + FORM_OVERHEAD);
    parser.setFileSizeMax(maximum);
    var items =
        parser.getItemIterator(
            new UploadContext() {
              @Override
              public long contentLength() {
                return request.getContentLengthLong();
              }

              @Override
              public String getCharacterEncoding() {
                return StandardCharsets.UTF_8.name();
              }

              @Override
              public String getContentType() {
                return request.getContentType();
              }

              @Override
              public InputStream getInputStream() throws IOException {
                return request.getInputStream();
              }
            });

    var fields = new LinkedHashMap<String, String>();
    Part archive = null;
    while (items.hasNext()) {
      var item = items.next();
      String name = item.getFieldName();
      try (var stream = item.openStream()) {
        if (item.isFormField()) {
          if (fields.containsKey(name)
              || !("_csrf".equals(name)
                  || "formToken".equals(name)
                  || (!pack && "name".equals(name)))) throw invalid();
          byte[] value = stream.readNBytes(FIELD_BYTES + 1);
          if (value.length > FIELD_BYTES) throw invalid();
          fields.put(name, new String(value, StandardCharsets.UTF_8));
        } else {
          if (archive != null || !"file".equals(name)) throw invalid();
          var file =
              (DiskFileItem) factory.createItem(name, item.getContentType(), false, item.getName());
          files.add(file);
          file.setHeaders(item.getHeaders());
          try (var output = file.getOutputStream()) {
            stream.transferTo(output);
          }
          archive = new ApplicationPart(file, directory);
          if (!file.isInMemory())
            request.setAttribute(ARCHIVE_PATH, file.getStoreLocation().toPath());
        }
      }
    }
    return new ArchiveRequest(request, fields, archive);
  }

  public void deny(
      HttpServletRequest request, HttpServletResponse response, AccessDeniedException failure)
      throws IOException, ServletException {
    if (org.springframework.web.util.WebUtils.getNativeRequest(request, ArchiveRequest.class)
        == null) {
      defaultDenial.handle(request, response, failure);
      return;
    }
    // Render here so an error dispatch cannot try to parse the consumed multipart body again.
    render(
        request,
        response,
        new CampaignException(
            failure instanceof CsrfException ? Code.CSRF_INVALID : Code.FORBIDDEN));
  }

  private void render(
      HttpServletRequest request, HttpServletResponse response, CampaignException failure)
      throws IOException, ServletException {
    response.setHeader("Cache-Control", "no-store");
    var result = errors.getObject().resolveException(request, response, null, failure);
    if (result == null) {
      response.sendError(CampaignErrorAdvice.asProblem(failure).getStatus());
    } else if (result.getViewName() != null) {
      if (result.getStatus() != null) response.setStatus(result.getStatus().value());
      try {
        for (var resolver : views.orderedStream().toList()) {
          var view = resolver.resolveViewName(result.getViewName(), request.getLocale());
          if (view != null) {
            view.render(result.getModel(), request, response);
            return;
          }
        }
        throw new ServletException("Missing archive upload error view");
      } catch (Exception renderFailure) {
        throw new ServletException(renderFailure);
      }
    }
  }

  private static CampaignException size() {
    return new CampaignException(Code.CONTENT_INVALID, Map.of("rule", "size"));
  }

  private static CampaignException invalid() {
    return new CampaignException(Code.VALIDATION_FAILED);
  }

  private static final class ArchiveRequest extends HttpServletRequestWrapper {
    private final Map<String, String> fields;
    private final Part archive;

    ArchiveRequest(HttpServletRequest request, Map<String, String> fields, Part archive) {
      super(request);
      this.fields = fields;
      this.archive = archive;
    }

    @Override
    public String getParameter(String name) {
      return fields.get(name);
    }

    @Override
    public java.util.Enumeration<String> getParameterNames() {
      return Collections.enumeration(fields.keySet());
    }

    @Override
    public String[] getParameterValues(String name) {
      String value = fields.get(name);
      return value == null ? null : new String[] {value};
    }

    @Override
    public Map<String, String[]> getParameterMap() {
      var result = new LinkedHashMap<String, String[]>();
      fields.forEach((name, value) -> result.put(name, new String[] {value}));
      return Collections.unmodifiableMap(result);
    }

    @Override
    public Collection<Part> getParts() {
      return archive == null ? java.util.List.of() : java.util.List.of(archive);
    }

    @Override
    public Part getPart(String name) {
      return "file".equals(name) ? archive : null;
    }
  }
}
