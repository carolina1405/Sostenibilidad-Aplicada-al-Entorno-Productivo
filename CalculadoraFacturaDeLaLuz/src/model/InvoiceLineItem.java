package model;

import java.math.BigDecimal;

public record InvoiceLineItem(String code, String description, BigDecimal rawAmount, BigDecimal amount) {
}
