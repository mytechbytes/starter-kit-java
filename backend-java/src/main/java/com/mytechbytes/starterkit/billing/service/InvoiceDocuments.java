package com.mytechbytes.starterkit.billing.service;

import com.mytechbytes.starterkit.common.text.Sentence;
import com.mytechbytes.starterkit.billing.dto.BillingMessage;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.mytechbytes.starterkit.admin.service.PlatformSettings;
import com.mytechbytes.starterkit.billing.dto.BillingViews;
import com.mytechbytes.starterkit.billing.dto.Party;
import com.mytechbytes.starterkit.billing.service.pdf.PdfSheet;
import com.mytechbytes.starterkit.billing.service.pdf.PdfSheet.Align;
import com.mytechbytes.starterkit.billing.service.pdf.PdfSheet.Then;
import com.mytechbytes.starterkit.common.access.Principal;
import com.mytechbytes.starterkit.common.text.Translator;
import com.mytechbytes.starterkit.users.service.UserService;
import org.springframework.stereotype.Service;

/** An invoice as a document to keep, in the language asked for, or else the reader's own. */
@Service
public class InvoiceDocuments {

    private static final double WIDTH = PdfSheet.WIDTH;
    private static final double LINE = PdfSheet.LINE;
    private static final double MARGIN = PdfSheet.MARGIN;
    private static final double HEIGHT = 297;
    private static final String[] HINDI_MONTHS = {"जनवरी", "फ़रवरी", "मार्च", "अप्रैल", "मई", "जून", "जुलाई", "अगस्त",
            "सितंबर", "अक्तूबर", "नवंबर", "दिसंबर"};

    public record Document(String name, byte[] bytes) {
    }

    private final Translator translator;
    private final UserService users;
    private final PlatformSettings platform;

    InvoiceDocuments(Translator translator, UserService users, PlatformSettings platform) {
        this.translator = translator;
        this.users = users;
        this.platform = platform;
    }

    private String language(String asked) {
        if (asked != null && translator.languages().contains(asked)) {
            return asked;
        }
        // A program has no language of its own: it gets the platform's.
        return Principal.current().filter(who -> who.key() == null).flatMap(who -> users.find(who.userId()))
                .map(account -> account.language()).orElseGet(platform::language);
    }

    public Document of(BillingViews.InvoiceDetail detail, String asked) {
        var number = detail.invoice().number();
        return new Document(number == null ? "draft-invoice.pdf" : number + ".pdf",
                new Writing(language(asked)).invoice(detail));
    }

    public Document of(BillingViews.Note note, String asked) {
        return new Document(note.note().number() + ".pdf", new Writing(language(asked)).creditNote(note));
    }

    /** One document being written. */
    private final class Writing {

        private final String language;
        private final PdfSheet sheet = new PdfSheet();

        Writing(String language) {
            this.language = language;
        }

        private String say(Sentence words) {
            return translator.phrase(language, words.english());
        }

        private String day(LocalDate day) {
            return language.equals("hi")
                    ? day.getDayOfMonth() + " " + HINDI_MONTHS[day.getMonthValue() - 1] + " " + day.getYear()
                    : day.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH));
        }

        private Sentence standing(String status) {
            return switch (status) {
                case "draft" -> BillingMessage.PDF_DRAFT;
                case "pending" -> BillingMessage.PDF_UNPAID;
                case "partially_paid" -> BillingMessage.PDF_PARTLY_PAID;
                case "paid" -> BillingMessage.PDF_PAID;
                case "refunded" -> BillingMessage.PDF_REFUNDED;
                default -> BillingMessage.PDF_CANCELLED;
            };
        }

        byte[] invoice(BillingViews.InvoiceDetail detail) {
            var invoice = detail.invoice();
            var number = invoice.number() == null ? say(BillingMessage.PDF_DRAFT) : invoice.number();
            var facts = new ArrayList<String[]>();
            facts.add(new String[] {say(BillingMessage.PDF_NUMBER), number});
            var status = say(standing(invoice.status()));
            if (invoice.overdue()) {
                status += ", " + say(BillingMessage.PDF_OVERDUE);
            }
            facts.add(new String[] {say(BillingMessage.PDF_STATUS), status});
            if (invoice.issuedAt() != null) {
                facts.add(new String[] {say(BillingMessage.PDF_ISSUED),
                        day(LocalDate.ofInstant(invoice.issuedAt(), ZoneOffset.UTC))});
            }
            if (invoice.dueOn() != null) {
                facts.add(new String[] {say(BillingMessage.PDF_DUE), day(invoice.dueOn())});
            }
            if (!detail.placeOfSupply().isEmpty()) {
                facts.add(new String[] {say(BillingMessage.PDF_PLACE), detail.placeOfSupply()});
            }
            if (!detail.taxCode().isEmpty()) {
                facts.add(new String[] {say(BillingMessage.PDF_SAC), detail.taxCode()});
            }
            top(say(BillingMessage.PDF_INVOICE_HEADING), facts, detail.billedFrom(), detail.billedTo(), invoice.teamName());
            var currency = invoice.currency();
            table(detail.items(), currency);
            sum(say(BillingMessage.PDF_SUBTOTAL), currency, invoice.subtotalMinor(), false);
            if (invoice.discountMinor() > 0) {
                sum(say(BillingMessage.PDF_DISCOUNT) + " (" + translator.phrase(language, invoice.discountLabel()) + ")",
                        currency, -invoice.discountMinor(), false);
            }
            taxes(invoice.taxLabel(), invoice.taxRateBps(), invoice.taxMinor(), detail.taxLines(), currency);
            sum(say(BillingMessage.PDF_TOTAL), currency, invoice.totalMinor(), true);
            if (invoice.paidMinor() > 0) {
                sum(say(BillingMessage.PDF_PAID), currency, invoice.paidMinor(), false);
            }
            if (invoice.creditedMinor() > 0) {
                sum(say(BillingMessage.PDF_CREDIT), currency, invoice.creditedMinor(), false);
            }
            if (invoice.refundedMinor() > 0) {
                sum(say(BillingMessage.PDF_REFUNDED), currency, invoice.refundedMinor(), false);
            }
            if (invoice.number() != null && !invoice.status().equals("cancelled")) {
                sum(say(BillingMessage.PDF_BALANCE_DUE), currency, invoice.outstandingMinor(), true);
            }
            note(say(BillingMessage.PDF_TAX_HEADING), detail.taxNote());
            note(say(BillingMessage.PDF_NOTES), detail.notes());
            return sheet.finish(say(BillingMessage.PDF_INVOICE) + " " + number, detail.billedFrom().name(), number,
                    say(BillingMessage.PDF_PAGE));
        }

        byte[] creditNote(BillingViews.Note found) {
            var note = found.note();
            var facts = new ArrayList<String[]>();
            facts.add(new String[] {say(BillingMessage.PDF_NUMBER), note.number()});
            facts.add(new String[] {say(BillingMessage.PDF_ISSUED),
                    day(LocalDate.ofInstant(note.issuedAt(), ZoneOffset.UTC))});
            facts.add(new String[] {say(BillingMessage.PDF_INVOICE), found.invoiceNumber()});
            if (!found.placeOfSupply().isEmpty()) {
                facts.add(new String[] {say(BillingMessage.PDF_PLACE), found.placeOfSupply()});
            }
            if (!found.taxCode().isEmpty()) {
                facts.add(new String[] {say(BillingMessage.PDF_SAC), found.taxCode()});
            }
            top(say(BillingMessage.PDF_CREDIT_NOTE_HEADING), facts, found.billedFrom(), found.billedTo(), "");
            var currency = note.currency();
            table(List.of(new BillingViews.Item(note.reason(), 1, found.subtotalMinor(), found.subtotalMinor())),
                    currency);
            sum(say(BillingMessage.PDF_SUBTOTAL), currency, found.subtotalMinor(), false);
            taxes(found.taxLabel(), found.taxRateBps(), note.taxMinor(), found.taxLines(), currency);
            sum(say(BillingMessage.PDF_TOTAL), currency, note.totalMinor(), true);
            if (note.forgivenMinor() > 0) {
                sum(say(BillingMessage.PDF_NOT_OWED), currency, note.forgivenMinor(), false);
            }
            if (note.balanceMinor() > 0) {
                sum(say(BillingMessage.PDF_KEPT_CREDIT), currency, note.balanceMinor(), false);
            }
            return sheet.finish(say(BillingMessage.PDF_CREDIT_NOTE) + " " + note.number(), found.billedFrom().name(),
                    note.number(), say(BillingMessage.PDF_PAGE));
        }

        private void top(String heading, List<String[]> facts, Party from, Party to, String otherwise) {
            var top = sheet.y();
            sheet.font(true, 15, false);
            sheet.paragraph(WIDTH * 0.5, 7, blank(from.name(), say(BillingMessage.PDF_SELLER)));
            sheet.font(false, 9, true);
            for (var text : new String[] {from.address(), taxId(from)}) {
                if (!text.isEmpty()) {
                    sheet.paragraph(WIDTH * 0.5, LINE, text);
                }
            }
            var below = sheet.y();
            sheet.moveTo(MARGIN + WIDTH * 0.5, top);
            sheet.font(true, 22, false);
            sheet.cell(WIDTH * 0.5, 10, heading, Align.RIGHT, Then.BELOW, false);
            sheet.font(false, 10, false);
            for (var fact : facts) {
                sheet.cell(WIDTH * 0.5, LINE, fact[0] + ": " + fact[1], Align.RIGHT, Then.BELOW, false);
            }
            sheet.moveTo(MARGIN, Math.max(below, sheet.y()) + 8);
            sheet.font(true, 9, true);
            sheet.cell(WIDTH, LINE, say(BillingMessage.PDF_BILLED_TO), Align.LEFT, Then.BELOW, false);
            sheet.font(true, 11, false);
            sheet.paragraph(WIDTH, 6, blank(to.name(), otherwise));
            sheet.font(false, 10, false);
            for (var text : new String[] {to.contact(), to.email(), to.address(), taxId(to)}) {
                if (!text.isEmpty()) {
                    sheet.paragraph(WIDTH, LINE, text);
                }
            }
            sheet.down(7);
        }

        private String taxId(Party party) {
            return party.taxId().isEmpty() ? "" : say(BillingMessage.PDF_TAX_ID) + ": " + party.taxId();
        }

        private void table(List<BillingViews.Item> items, String currency) {
            var columns = new double[] {WIDTH - 18 - 36 - 36, 18, 36, 36};
            head(columns);
            for (var item : items) {
                var rows = sheet.lines(item.description(), columns[0]);
                if (sheet.y() + rows.size() * LINE > HEIGHT - MARGIN - 14) {
                    sheet.newPage();
                    head(columns);
                }
                var at = sheet.y();
                sheet.paragraph(columns[0], LINE, item.description());
                var next = sheet.y();
                sheet.moveTo(MARGIN + columns[0], at);
                sheet.cell(columns[1], LINE, Integer.toString(item.quantity()), Align.RIGHT, Then.RIGHT, false);
                sheet.cell(columns[2], LINE, Money.format(item.unitAmountMinor(), currency), Align.RIGHT, Then.RIGHT,
                        false);
                sheet.cell(columns[3], LINE, Money.format(item.amountMinor(), currency), Align.RIGHT, Then.RIGHT,
                        false);
                sheet.moveTo(MARGIN, next + 1.8);
            }
            sheet.rule();
            sheet.down(3);
            if (sheet.y() > HEIGHT - MARGIN - 62) {
                sheet.newPage();
            }
        }

        private void head(double[] columns) {
            sheet.font(true, 9, true);
            var titles = new BillingMessage[] {BillingMessage.PDF_DESCRIPTION, BillingMessage.PDF_QTY, BillingMessage.PDF_UNIT_PRICE,
                    BillingMessage.PDF_AMOUNT};
            for (var i = 0; i < titles.length; i++) {
                sheet.cell(columns[i], 7, say(titles[i]), i == 0 ? Align.LEFT : Align.RIGHT, Then.RIGHT, true);
            }
            sheet.down(8.5);
            sheet.font(false, 10, false);
        }

        private void sum(String label, String currency, long amount, boolean strong) {
            sheet.font(strong, 10, false);
            sheet.moveTo(MARGIN + WIDTH - 112, sheet.y());
            sheet.cell(70, 6, label, Align.RIGHT, Then.RIGHT, false);
            sheet.cell(42, 6, Money.format(amount, currency), Align.RIGHT, Then.NEXT_LINE, false);
        }

        private void taxes(String label, int rate, long amount, List<BillingViews.TaxLine> parts, String currency) {
            for (var part : parts) {
                sum(part.label() + " " + percent(part.rateBps()) + "%", currency, part.minor(), false);
            }
            if (parts.isEmpty() && amount > 0) {
                sum(blank(label, say(BillingMessage.PDF_TAX)) + " " + percent(rate) + "%", currency, amount, false);
            }
        }

        private void note(String heading, String text) {
            if (text.isEmpty()) {
                return;
            }
            sheet.down(8);
            sheet.font(true, 9, true);
            sheet.cell(WIDTH, LINE, heading, Align.LEFT, Then.BELOW, false);
            sheet.font(false, 10, false);
            sheet.paragraph(WIDTH, LINE, text);
        }
    }

    private static String blank(String text, String otherwise) {
        return text.isEmpty() ? otherwise : text;
    }

    private static String percent(int bps) {
        return java.math.BigDecimal.valueOf(bps, 2).stripTrailingZeros().toPlainString();
    }
}
