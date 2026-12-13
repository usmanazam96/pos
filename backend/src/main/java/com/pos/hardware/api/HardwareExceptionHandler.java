package com.pos.hardware.api;
import com.pos.platform.api.SetupException;
import com.pos.platform.api.SetupExceptionHandler;
import com.pos.catalog.application.CatalogException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
@RestControllerAdvice(basePackages="com.pos.hardware.api")
public class HardwareExceptionHandler extends SetupExceptionHandler {
  @ExceptionHandler(CatalogException.class) public ResponseEntity<Problem> catalogRefusal(CatalogException failure){return rejected(new SetupException(failure.code(),failure.status()));}
}
