export const barcodeCalculationText = {
  title: 'Calculate a barcode check digit',
  notice: 'Enter the supplied digits without the final check digit: 12 for EAN-13 or 11 for UPC-A. Leading zeros are preserved.',
  boundary: 'This calculates a checksum only. It does not allocate a number, verify ownership, check availability, assign a barcode or authorize trading.',
  format: 'Calculation barcode format', digits: 'Digits without check digit',
  submit: 'Calculate check digit', loading: 'Calculating check digit…',
  invalid: 'Enter exactly 12 ASCII digits for EAN-13 or 11 for UPC-A, without spaces.',
  unavailable: 'The check digit could not be calculated. Check your access and connection, then try again.',
  result: 'Calculated barcode number', value: 'Complete number', digit: 'Calculated check digit', canonical: 'Canonical GTIN-14',
}
