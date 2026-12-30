package com.devcity.retailos.catalog.internal.model;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.catalog.internal.model.Barcode.Type;
import com.devcity.retailos.catalog.internal.model.BarcodeFormat.Problem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** CATL-05: how each kind of barcode is checked and stored (F-101). */
class BarcodeFormatTest {

  @ParameterizedTest(name = "{0} {1} is stored as {2}")
  @CsvSource({
    "EAN13, 4791234567891, 4791234567891",
    "EAN13, ' 4006381333931 ', 4006381333931",
    // A 12-digit UPC-A is an EAN-13 starting with 0.
    "EAN13, 036000291452, 0036000291452",
    // The GTIN of a GS1 2D code is kept as 14 digits.
    "GS1_DM, 09501101020917, 09501101020917",
    "GS1_DM, 9501101020917, 09501101020917",
    "GS1_DM, 96385074, 00000096385074",
    // CATL-06: a whole 2D code scanned keeps its GTIN.
    "GS1_DM, ]d201095011010209171727093010A123, 09501101020917",
    "GS1_DM, 010950110102091717261231, 09501101020917",
    "GS1_DM, (01)09501101020917(17)270930(10)A123, 09501101020917",
    "PLU, 01234, 01234",
    "PLU, 7, 7",
    "INTERNAL, MP-400.b_2, MP-400.b_2"
  })
  void aGoodCodeIsStoredInItsOneForm(Type type, String raw, String stored) {
    BarcodeFormat.Checked checked = BarcodeFormat.check(type, raw);

    assertThat(checked.ok()).isTrue();
    assertThat(checked.code()).isEqualTo(stored);
  }

  @ParameterizedTest(name = "{0} {1}: {2}")
  @CsvSource({
    "EAN13, 4791234567892, CHECK_DIGIT",
    "EAN13, 036000291453, CHECK_DIGIT",
    "EAN13, 47912345678, FORMAT",
    "EAN13, 479123456789A, FORMAT",
    "GS1_DM, 09501101020918, CHECK_DIGIT",
    "GS1_DM, 123456789, FORMAT",
    // A whole 2D code (CATL-06) needs a right GTIN and right fields.
    "GS1_DM, (01)09501101020918(10)A1, CHECK_DIGIT",
    "GS1_DM, (01)09501101020917(17)261331, FORMAT",
    "GS1_DM, (10)A123(17)270930, FORMAT",
    "PLU, 1234567, FORMAT",
    "PLU, 12a, FORMAT",
    "INTERNAL, 'MP 400', FORMAT",
    "INTERNAL, MP/400, FORMAT",
    "INTERNAL, '', FORMAT"
  })
  void aWrongCodeSaysWhatIsWrong(Type type, String raw, Problem problem) {
    BarcodeFormat.Checked checked = BarcodeFormat.check(type, raw);

    assertThat(checked.ok()).isFalse();
    assertThat(checked.problem()).isEqualTo(problem);
  }

  @Test
  void anEan13ItsUpcAndItsGtin14AreTheSameCode() {
    assertThat(BarcodeFormat.sameCodes("9501101020917"))
        .containsExactlyInAnyOrder("9501101020917", "09501101020917");
    assertThat(BarcodeFormat.sameCodes("09501101020917"))
        .containsExactlyInAnyOrder("09501101020917", "9501101020917");
    assertThat(BarcodeFormat.sameCodes("036000291452"))
        .containsExactlyInAnyOrder("036000291452", "00036000291452", "0036000291452");
    assertThat(BarcodeFormat.sameCodes("19501101020914")).containsExactly("19501101020914");
    assertThat(BarcodeFormat.sameCodes("MP-400")).containsExactly("MP-400");
  }
}
