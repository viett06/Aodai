package com.viet.aodai.core.common.exception;


import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@ControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String,String>> handleValidationException(MethodArgumentNotValidException ex){
        Map<String, String> errors = new HashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(error -> {
            errors.put(error.getField(), error.getDefaultMessage());
        });
        return ResponseEntity.badRequest().body(errors);
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<Map<String,String>> handleUserNotFoundException(UserNotFoundException ex){
        log.warn("User not found {}", ex.getMessage());
        Map<String, String> errors = new HashMap<>();
        errors.put("message", "User not found");
        return ResponseEntity.badRequest().body(errors);
    }
    @ExceptionHandler(StatusUserException.class)
    public ResponseEntity<Map<String,String>> handleStatusUserException(StatusUserException ex){
        log.warn("Account error status {}",ex.getMessage());
        Map<String, String> errors = new HashMap<>();
        errors.put("message","Account error status");
        return ResponseEntity.badRequest().body(errors);
    }
    @ExceptionHandler(PassWordErrorException.class)
    public ResponseEntity<Map<String,String>> handlePassWordErrorException(PassWordErrorException ex){
        log.warn("PassWord not correct {}",ex.getMessage());
        Map<String, String> errors = new HashMap<>();
        errors.put("message", ex.getMessage());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errors);
    }
    @ExceptionHandler(AccountIsLocked.class)
    public ResponseEntity<Map<String,String>> handleAccountIsLocked(AccountIsLocked ex){
        log.warn("Account is locked {}",ex.getMessage());
        Map<String, String> errors = new HashMap<>();
        errors.put("message","Account is locked");
        return ResponseEntity.badRequest().body(errors);
    }
    @ExceptionHandler(AuthException.class)
    public ResponseEntity<Map<String,String>> handleAuthException(AuthException ex){
        log.warn("Auth error {}",ex.getMessage());
        Map<String, String> errors = new HashMap<>();
        errors.put("message", ex.getMessage());
        return ResponseEntity.badRequest().body(errors);
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<Map<String,String>> handleResourceNotFoundException(ResourceNotFoundException ex){
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(DuplicateResourceException.class)
    public ResponseEntity<Map<String,String>> handleDuplicateResourceException(DuplicateResourceException ex){
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(ImageStorageException.class)
    public ResponseEntity<Map<String,String>> handleImageStorageException(ImageStorageException ex){
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(OtpNotConfiguredException.class)
    public ResponseEntity<Map<String,String>> handleOtpNotConfiguredException(OtpNotConfiguredException ex){
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(PaymentGatewayException.class)
    public ResponseEntity<Map<String,String>> handlePaymentGatewayException(PaymentGatewayException ex){
        log.error("Payment gateway error", ex);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("message", ex.getMessage()));
    }

    // 401 để frontend biết phải đăng nhập lại
    @ExceptionHandler(InvalidTokenException.class)
    public ResponseEntity<Map<String,String>> handleInvalidTokenException(InvalidTokenException ex){
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<Map<String,String>> handleTooManyRequestsException(TooManyRequestsException ex){
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(InvalidOrderStateException.class)
    public ResponseEntity<Map<String,String>> handleInvalidOrderStateException(InvalidOrderStateException ex){
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(InsufficientStockException.class)
    public ResponseEntity<Map<String, Object>> handleInsufficientStockException(InsufficientStockException ex){
        Map<String, Object> errors = new HashMap<>();
        errors.put("message", ex.getMessage());
        errors.put("id", ex.getId());
        errors.put("inventoryQuantity", ex.getInventoryQuantity());
        errors.put("itemQuantity", ex.getItemQuantity());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(errors);
    }



}
