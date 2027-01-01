package com.atharva.erp_telecom.exception;


import com.atharva.erp_telecom.usage.InvalidUsageEventException;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import org.springframework.context.MessageSourceResolvable;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.atharva.erp_telecom.exception.custom_exceptions.*;
import org.springframework.web.context.request.WebRequest;

// The primary objective of this class will be to handle all the custom exceptions.
// This @RestControllerAdvice is only triggered when exceptions are propagated to and from the controller.
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /** PostgreSQL error codes. */
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String FOREIGN_KEY_VIOLATION = "23503";

    private ResponseEntity<Object> buildResponse(HttpStatus status,String message){
        Map<String,Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("status",status.value());
        body.put("error",status.getReasonPhrase());
        body.put("message",message);
        return new ResponseEntity<>(body,status);
    }

    @ExceptionHandler(UserAlreadyExistsException.class)
    public ResponseEntity<Object> handleUserAlreadyExists(UserAlreadyExistsException e){
        return buildResponse(HttpStatus.CONFLICT,e.getMessage());
    }

    @ExceptionHandler(RoleNotFoundException.class)
    public ResponseEntity<Object> handleRoleNotFound(RoleNotFoundException e){
        return buildResponse(HttpStatus.BAD_REQUEST,e.getMessage());
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Object> handleResourceNotFound(ResourceNotFoundException e){
        return buildResponse(HttpStatus.NOT_FOUND,e.getMessage());
    }

    @ExceptionHandler(InvalidUsageEventException.class)
    public ResponseEntity<Object> handleInvalidUsage(InvalidUsageEventException e){
        return buildResponse(HttpStatus.BAD_REQUEST,e.getMessage());
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ResponseEntity<Object> handleInvalidRequest(InvalidRequestException e){
        return buildResponse(HttpStatus.BAD_REQUEST,e.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ResponseEntity<Object> handleConflict(ConflictException e){
        return buildResponse(HttpStatus.CONFLICT,e.getMessage());
    }

    @ExceptionHandler(RepairRefusedException.class)
    public ResponseEntity<Object> handleRepairRefused(RepairRefusedException e){
        return buildResponse(HttpStatus.CONFLICT,e.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<Object> handleInvalidCredentials(InvalidCredentialsException ex) {
        return buildResponse(HttpStatus.UNAUTHORIZED, ex.getMessage());
    }

    @ExceptionHandler(InvalidJwtAuthenticationException.class)
    public ResponseEntity<Object> handleInvalidJwt(InvalidJwtAuthenticationException ex, WebRequest request) {
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("status", HttpStatus.UNAUTHORIZED.value());
        body.put("error", "Unauthorized");
        body.put("message", ex.getMessage());
        return new ResponseEntity<>(body, HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler(MalformedJwtTokenException.class)
    public ResponseEntity<Object> handleMalformedJwt(MalformedJwtTokenException ex) {
        Map<String, Object> body = new HashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("status", HttpStatus.UNAUTHORIZED.value());
        body.put("error", "Unauthorized");
        body.put("message", ex.getMessage());
        return new ResponseEntity<>(body, HttpStatus.UNAUTHORIZED);
    }

    @ExceptionHandler
    public ResponseEntity<Object> handleAccessDenied(AccessDeniedException exception) {
        Map<String, Object> body = new HashMap<>();
        body.put("error", "Access Denied. Insufficient Privilege.");
        body.put("timestamp", LocalDateTime.now());
        // 403, not 401: the caller is authenticated but lacks the role.
        body.put("status", HttpStatus.FORBIDDEN.value());
        body.put("message", exception.getMessage());
        return new ResponseEntity<>(body, HttpStatus.FORBIDDEN);
    }

    /**
     * Custom ExceptionHandling for Product GET API
     */
    @ExceptionHandler(ProductNotFoundException.class)
    public ResponseEntity<CustomErrorResponse> handleProductNotFound(ProductNotFoundException exception, HttpServletRequest request){
        CustomErrorResponse errorResponse = new CustomErrorResponse(
                LocalDateTime.now(),
                HttpStatus.NOT_FOUND,
                "Requested Product NOT FOUND",
                request.getRequestURI(),
                exception.getMessage()

        );
        return new ResponseEntity<>(errorResponse,HttpStatus.NOT_FOUND);
    }
    /**
     * Custom Error handling for ChargePlan not found.
     */
    @ExceptionHandler
    public ResponseEntity<Object> handleChargePlanNotFound(ChargePlanNotFoundException exception, HttpServletRequest request){
        CustomErrorResponse errorResponse = new CustomErrorResponse(
                LocalDateTime.now(),
                HttpStatus.NOT_FOUND,
                "Requested ChargePlan NOT FOUND",
                request.getRequestURI(),
                exception.getMessage()
        );
        return new ResponseEntity<>(errorResponse,HttpStatus.NOT_FOUND);
    }
    /**
     * Custom Error handling for Illegal Posting rule.
     */
    @ExceptionHandler(IllegalPostingRuleException.class)
    public ResponseEntity<CustomErrorResponse> handleIllegalPostingRule(IllegalPostingRuleException exception, HttpServletRequest request){
        CustomErrorResponse errorResponse = new CustomErrorResponse(
                LocalDateTime.now(),
                HttpStatus.NOT_FOUND,
                "Illegal operation in the Posting Rules.",
                request.getRequestURI(),
                exception.getMessage()
        );
        return new ResponseEntity<>(errorResponse,HttpStatus.NOT_FOUND);
    }

    /**
     * Custom ExceptionHandling for Order GET API
     */
    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<CustomErrorResponse> handleOrderNotFound(OrderNotFoundException exception, HttpServletRequest request){
        CustomErrorResponse errorResponse = new CustomErrorResponse(
                LocalDateTime.now(),
                HttpStatus.NOT_FOUND,
                "Requested Order NOT FOUND",
                request.getRequestURI(),
                exception.getMessage()

        );
        return new ResponseEntity<>(errorResponse,HttpStatus.NOT_FOUND);
    }


    @ExceptionHandler(PostingPeriodException.class)
    public ResponseEntity<CustomErrorResponse> handlePostingPeriodException(PostingPeriodException exception, HttpServletRequest request){
        CustomErrorResponse errorResponse = new CustomErrorResponse(
                LocalDateTime.now(),
                HttpStatus.NOT_FOUND,
                "Illegal Operation in Specified Period.",
                request.getRequestURI(),
                exception.getMessage()
        );
        return new ResponseEntity<>(errorResponse,HttpStatus.NOT_FOUND);
    }

    // @Valid on a request body failed: 400 with one message per field.
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Object> handleInvalidBody(MethodArgumentNotValidException ex) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        ex.getBindingResult().getGlobalErrors()
                .forEach(error -> fieldErrors.putIfAbsent(error.getObjectName(), error.getDefaultMessage()));
        return validationResponse("fieldErrors", fieldErrors);
    }

    // Constraints on method parameters (e.g. @NotEmpty List<@Valid CurrencyRequest>) failed. Without this handler the
    // catch-all below would answer 500.
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Object> handleInvalidParameters(HandlerMethodValidationException ex) {
        List<String> errors = new ArrayList<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            String prefix = result.getContainerIndex() != null ? "[" + result.getContainerIndex() + "]." : "";
            if (result instanceof ParameterErrors parameterErrors) {
                for (FieldError error : parameterErrors.getFieldErrors()) {
                    errors.add(prefix + error.getField() + ": " + error.getDefaultMessage());
                }
            } else {
                String name = result.getMethodParameter().getParameterName();
                for (MessageSourceResolvable error : result.getResolvableErrors()) {
                    errors.add(prefix + name + ": " + error.getDefaultMessage());
                }
            }
        }
        return validationResponse("errors", errors);
    }

    private ResponseEntity<Object> validationResponse(String detailKey, Object details) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", LocalDateTime.now());
        body.put("status", HttpStatus.BAD_REQUEST.value());
        body.put("error", HttpStatus.BAD_REQUEST.getReasonPhrase());
        body.put("message", "Validation failed");
        body.put(detailKey, details);
        return new ResponseEntity<>(body, HttpStatus.BAD_REQUEST);
    }

    /**
     * The database refused the change: 409 when the value is taken or the row is still in use. That is a question of the
     * data, which the client can solve. Anything else, such as an empty required column, is our mistake and stays a 500.
     */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<Object> handleDataIntegrity(DataIntegrityViolationException ex, HttpServletRequest request) {
        String state = ex.getCause() instanceof ConstraintViolationException violation ? violation.getSQLState() : null;
        if (UNIQUE_VIOLATION.equals(state)) {
            return buildResponse(HttpStatus.CONFLICT, "An entry with this key already exists.");
        }
        if (FOREIGN_KEY_VIOLATION.equals(state)) {
            return buildResponse(HttpStatus.CONFLICT, "Other data still uses this entry, or it refers to data that does not exist.");
        }
        return handleGeneral(ex, request);
    }

    // Generic method for handling anything else that the sever is unable to handle.
    // The client gets a plain message; the details (message and stack trace) go only to the server log, because
    // they can reveal SQL, table names, class names and data.
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleGeneral(Exception ex, HttpServletRequest request) {
        // Access denied has its own handler above (403). Authentication errors raised inside a controller are 401.
        if (ex instanceof AuthenticationException) {
            return buildResponse(HttpStatus.UNAUTHORIZED, "Authentication required.");
        }
        if (ex instanceof HttpMessageNotReadableException || ex instanceof TypeMismatchException) {
            // Unreadable JSON body or a parameter of the wrong type: the client's mistake, not a server error.
            return buildResponse(HttpStatus.BAD_REQUEST, "Malformed request: the body or a parameter could not be read.");
        }
        if (ex instanceof ErrorResponse springError) {
            // Spring MVC's own errors (bad JSON, missing parameter, wrong method...) keep their 4xx status.
            HttpStatus status = HttpStatus.resolve(springError.getStatusCode().value());
            if (status != null && status.is4xxClientError()) {
                return buildResponse(status, springError.getBody().getDetail());
            }
        }
        log.error("Unhandled error on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return buildResponse(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected server error. The details are in the server log.");
    }
}
