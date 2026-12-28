package com.github.sbadolankaur.rpg.campaign.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.security.Principal;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.ModelAndView;

@ControllerAdvice
class CampaignErrorAdvice {
  private final ObjectProvider<SettingDecisionPanel> settings;

  CampaignErrorAdvice(ObjectProvider<SettingDecisionPanel> settings) {
    this.settings = settings;
  }

  @ExceptionHandler(exception = CampaignException.class, produces = "text/html")
  ModelAndView browserError(
      CampaignException failure,
      HttpServletRequest request,
      HttpServletResponse response,
      Principal principal) {
    if (failure.code() == CampaignException.Code.SETTING_DECISION_REQUIRED) {
      var panel = settings.getIfAvailable();
      if (panel != null) {
        var view = panel.hold(request, principal, failure);
        if (view != null) {
          if (CampaignWeb.htmx(request)) {
            response.setHeader(
                "HX-Redirect", request.getContextPath() + view.getModel().get("pendingUrl"));
          }
          return view;
        }
      }
    }
    retryHeader(failure, response);
    ProblemDetail problem = asProblem(failure);
    var view = new ModelAndView("demo-campaign-error");
    view.setStatus(HttpStatus.valueOf(problem.getStatus()));
    view.addObject("code", failure.code().name());
    view.addObject("detail", problem.getDetail());
    // The account menu on the error page names the person, as it does on every other page.
    view.addObject("viewerName", principal == null ? null : principal.getName());
    return view;
  }

  @ExceptionHandler(exception = CampaignException.class, produces = "application/problem+json")
  @ResponseBody
  ProblemDetail campaignError(CampaignException failure, HttpServletResponse response) {
    retryHeader(failure, response);
    return asProblem(failure);
  }

  @ExceptionHandler(exception = MaxUploadSizeExceededException.class, produces = "text/html")
  ModelAndView browserUploadTooLarge(
      HttpServletRequest request, HttpServletResponse response, Principal principal) {
    return browserError(uploadFailure(request), request, response, principal);
  }

  @ExceptionHandler(
      exception = MaxUploadSizeExceededException.class,
      produces = "application/problem+json")
  @ResponseBody
  ProblemDetail uploadTooLarge(HttpServletRequest request, HttpServletResponse response) {
    return campaignError(uploadFailure(request), response);
  }

  private static CampaignException uploadFailure(HttpServletRequest request) {
    String path = request.getRequestURI();
    if ("/imports".equals(path) || path.matches("/campaigns/[0-9a-f-]{36}/packs"))
      return new CampaignException(
          CampaignException.Code.CONTENT_INVALID, java.util.Map.of("rule", "size"));
    return new CampaignException(CampaignException.Code.ASSET_INVALID);
  }

  private static void retryHeader(CampaignException failure, HttpServletResponse response) {
    if (failure.retryAfter() > 0) {
      response.setHeader("Retry-After", Long.toString(failure.retryAfter()));
    }
  }

  private static ProblemDetail asProblem(CampaignException failure) {
    HttpStatus status =
        switch (failure.code()) {
          case NOT_FOUND -> HttpStatus.NOT_FOUND;
          case FORBIDDEN, INVITE_INVALID, CSRF_INVALID, REACTION_NOT_PERMITTED ->
              HttpStatus.FORBIDDEN;
          case VALIDATION_FAILED ->
              failure.ruleRefusal() ? HttpStatus.UNPROCESSABLE_CONTENT : HttpStatus.BAD_REQUEST;
          case IDEMPOTENCY_KEY_CONFLICT,
              CAMPAIGN_VERSION_CONFLICT,
              SESSION_NOT_ACTIVE,
              PACK_REVIEW_STALE,
              ENCOUNTER_ACTIVE,
              ENCOUNTER_STARTED,
              ENCOUNTER_VERSION_CONFLICT,
              MANUAL_MOVE_NOT_ALLOWED,
              REACTION_PENDING,
              REST_PENDING,
              SETTING_DECISION_REQUIRED,
              LAST_ADMINISTRATOR ->
              HttpStatus.CONFLICT;
          case RATE_LIMITED -> HttpStatus.TOO_MANY_REQUESTS;
          case SETTING_INVALID,
              PACK_NOT_ENABLED,
              CONTENT_INVALID,
              NOT_YOUR_TURN,
              NO_ACTIONS_LEFT,
              TARGET_OUT_OF_RANGE,
              INVALID_PATH,
              PLACEMENT_INVALID,
              CAST_TIME_TOO_LONG,
              CAST_ARMOR_NOT_PROFICIENT,
              CAST_NO_CLEAR_PATH,
              CAST_COMPONENTS_MISSING,
              SPELL_BONUS_ACTION_RULE,
              TOTAL_COVER,
              INVALID_TARGET,
              REACTION_OPTION_INVALID,
              REACTION_NOT_AVAILABLE,
              FEATURE_INPUT_INVALID,
              FEATURE_NOT_AVAILABLE,
              FEATURE_USES_EXHAUSTED,
              REST_NOT_ALLOWED,
              REST_TOO_SHORT,
              HIT_DICE_UNAVAILABLE,
              ASSET_INVALID ->
              HttpStatus.UNPROCESSABLE_CONTENT;
        };
    String detail =
        switch (failure.code()) {
          case NOT_FOUND -> "This page could not be found.";
          case LAST_ADMINISTRATOR ->
              "This is the only administrator account. Keep it active. The installation needs one administrator.";
          case INVALID_PATH -> "Choose a square the creature can move to.";
          case PLACEMENT_INVALID -> "Choose an unoccupied space that fits the creature.";
          case FORBIDDEN -> "You do not have permission to perform this action.";
          case CSRF_INVALID -> "Reload the page before submitting the form.";
          case VALIDATION_FAILED ->
              "PACK_LIFECYCLE_IN_V1_5".equals(failure.details().get("reason"))
                  ? "Enabling, disabling and deleting packs are available from version 1.5."
                  : "Check the form and send it again.";
          case IDEMPOTENCY_KEY_CONFLICT -> "Open a new form before making another change.";
          case INVITE_INVALID -> "That code could not be used. Ask the DM for a new one.";
          case RATE_LIMITED -> "Too many attempts. Wait before trying again.";
          case CAMPAIGN_VERSION_CONFLICT -> "This changed while you were looking at it.";
          case SESSION_NOT_ACTIVE -> "Start or resume the session before taking that action.";
          case SETTING_INVALID -> "Choose an allowed value for the setting.";
          case PACK_NOT_ENABLED -> "Ask the DM to enable the content pack for this campaign.";
          case PACK_REVIEW_STALE -> "Review the current pack changes again.";
          case CONTENT_INVALID -> "Resolve the issues shown in the content pack review.";
          case ENCOUNTER_VERSION_CONFLICT -> "This changed while you were looking at it.";
          case MANUAL_MOVE_NOT_ALLOWED -> "Use the encounter map to move this creature.";
          case REACTION_PENDING ->
              "Resolve or cancel the pending reaction before taking another action.";
          case REACTION_OPTION_INVALID -> "Choose one of the offered reactions.";
          case REACTION_NOT_AVAILABLE -> "This reaction is no longer available.";
          case REACTION_NOT_PERMITTED -> "You do not have permission to answer this reaction.";
          case FEATURE_INPUT_INVALID -> "Check the input for this feature.";
          case FEATURE_NOT_AVAILABLE -> "This creature cannot use that feature.";
          case FEATURE_USES_EXHAUSTED -> "This creature has no uses of that feature left.";
          case ENCOUNTER_ACTIVE -> "End the active encounter before doing this.";
          case ENCOUNTER_STARTED -> "This encounter has already started.";
          case NOT_YOUR_TURN -> "Choose the creature whose turn it is.";
          case NO_ACTIONS_LEFT -> "This creature has no action left for that.";
          case TARGET_OUT_OF_RANGE -> "This target is out of range.";
          case CAST_TIME_TOO_LONG -> "Cast this spell outside the encounter.";
          case CAST_ARMOR_NOT_PROFICIENT ->
              "The caster lacks proficiency with their equipped armor or shield.";
          case CAST_NO_CLEAR_PATH -> "This spell needs a clear path to its target.";
          case CAST_COMPONENTS_MISSING -> "The caster cannot provide the spell's components.";
          case SPELL_BONUS_ACTION_RULE ->
              "This spell cannot be combined with the caster's other spell this turn.";
          case TOTAL_COVER -> "This target is behind total cover.";
          case INVALID_TARGET -> "Choose another target.";
          case REST_PENDING -> "Finish the pending rest before changing the campaign.";
          case REST_NOT_ALLOWED -> "A selected character cannot rest in their current state.";
          case REST_TOO_SHORT -> "Increase the duration to the minimum for this rest.";
          case HIT_DICE_UNAVAILABLE -> "Choose a number of Hit Dice the character has left.";
          case SETTING_DECISION_REQUIRED -> "Set the campaign rules for this action first.";
          case ASSET_INVALID ->
              "Upload a PNG, JPEG or WebP image that is not animated and is within the size limits.";
        };
    var problem = ProblemDetail.forStatusAndDetail(status, detail);
    if (failure.code() == CampaignException.Code.INVALID_TARGET)
      problem.setTitle("That target cannot be chosen.");
    problem.setType(URI.create("urn:trpg:error:" + failure.code().name()));
    problem.setProperty("code", failure.code().name());
    if (!failure.fields().isEmpty()) problem.setProperty("errors", failure.fields());
    if (!failure.details().isEmpty()) problem.setProperty("details", failure.details());
    return problem;
  }
}
