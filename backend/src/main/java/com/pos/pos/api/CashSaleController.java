package com.pos.pos.api;
import com.pos.pos.application.*;
import com.pos.pos.application.CashSaleModels.*;
import com.pos.platform.api.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
@RestController @RequestMapping("/api/v1/pos")
public class CashSaleController {
 private final CashSaleService service;
 public CashSaleController(CashSaleService service){this.service=service;}
 @PostMapping("/cash-preparations/{id}/post") public ResponseEntity<Result> post(@PathVariable("id")UUID id,@RequestBody Input input,HttpServletRequest r){SetupRequests.noQuery(r);var h=Collections.list(r.getHeaders(HttpHeaders.IF_MATCH));if(h.isEmpty())throw new SetupException("IF_MATCH_REQUIRED",428);if(h.size()!=1||!h.getFirst().matches("\"[0-9]{1,18}\""))throw new SetupException("INVALID_IF_MATCH",400);long expected=Long.parseLong(h.getFirst().substring(1,h.getFirst().length()-1));var v=service.post(SetupRequests.key(r),id,expected,input);return response(201).header("Location","/api/v1/pos/cash-invoices/"+v.invoiceId()).eTag("\"0\"").body(v);}
 @GetMapping("/cash-invoices/{id}") public ResponseEntity<Invoice> get(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).eTag("\"0\"").body(service.get(id));}
 @GetMapping("/cash-invoices/{id}/receipt") public ResponseEntity<ReceiptDocument> receipt(@PathVariable("id")UUID id,HttpServletRequest r){SetupRequests.noQuery(r);return response(200).body(service.receipt(id));}
 private static ResponseEntity.BodyBuilder response(int code){return ResponseEntity.status(code).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);}
}
