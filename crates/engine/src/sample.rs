//! Built-in sample documents and templates (original text, generated in code).

use std::sync::Arc;
use inkwell_doc::para::InlineObject;
use inkwell_doc::props::{Align, Border, BorderStyle, Borders, CharProps, NumRef, Rgb, TabAlign, TabLeader, TabStop, TextColor};
use inkwell_doc::{Block, Document, ListKind, Paragraph, PartKind, Table, para_block};

fn para(text: &str) -> Paragraph {
    Paragraph::with_text(text, CharProps::default())
}

fn styled(text: &str, style: &str) -> Paragraph {
    para(text).styled(style)
}

/// Append text with formatting to a paragraph.
fn add(p: &mut Paragraph, text: &str, props: CharProps) {
    let at = p.len();
    let _ = p.insert_text(at, text, &props);
}

fn bold() -> CharProps {
    CharProps { bold: Some(true), ..Default::default() }
}
fn italic() -> CharProps {
    CharProps { italic: Some(true), ..Default::default() }
}

/// The showcase document: a short studio handbook with headings, lists, a table, a quote,
/// a footer with page numbers.
pub fn sample_document() -> Document {
    let mut d = Document::new();
    d.core.title = "The Open Studio Handbook".into();
    d.core.creator = "Inkwell".into();
    let mut b: Vec<Block> = Vec::new();
    b.push(Block::Para(styled("The Open Studio Handbook", "Title")));
    b.push(Block::Para(styled("How a small community of makers shares space, tools and time", "Subtitle")));
    let mut intro = para("Every Thursday evening the old print shop on Alder Street fills with people who make things. ");
    add(&mut intro, "Painters", bold());
    add(&mut intro, " set up by the north windows, ", CharProps::default());
    add(&mut intro, "letterpress", italic());
    add(
        &mut intro,
        " regulars claim the back room, and somebody always brings bread. This handbook collects what we have learned about running a shared studio: the routines that keep it pleasant, the tools we pool, and the small agreements that let thirty strangers become a crew.",
        CharProps::default(),
    );
    b.push(Block::Para(intro));
    b.push(Block::Para(styled("Why share a studio?", "Heading1")));
    b.push(Block::Para(para("Rent is the obvious reason, but it is not the best one. A shared room puts your work next to work you would never have seen otherwise. A ceramicist explains glaze chemistry to a comic artist; a photographer borrows a weaver's loom for a still life. The cross-talk is the point.")));
    let mut quote = styled("A studio is a place where unfinished things are welcome.", "Quote");
    quote.props.space_before = Some(12.0);
    b.push(Block::Para(quote));
    b.push(Block::Para(styled("What we agree on", "Heading2")));
    let mut num = (*d.numbering).clone();
    let bullets = num.add_list(ListKind::Bullet);
    let steps = num.add_list(ListKind::Numbered);
    d.numbering = Arc::new(num);
    for (lead, rest) in [
        ("Clean as you go. ", "Leave a table the way you would like to find it."),
        ("Label what is yours. ", "Unlabelled supplies on the commons shelf are fair game."),
        ("Ask before you borrow. ", "Even from the shelf, a quick note helps everyone keep track."),
        ("Quiet hours ", "run from 9 to 11 on weekday mornings."),
    ] {
        let mut p = Paragraph::new().styled("ListParagraph");
        add(&mut p, lead, bold());
        add(&mut p, rest, CharProps::default());
        p.props.numbering = Some(NumRef { num: bullets, level: 0 });
        b.push(Block::Para(p));
    }
    b.push(Block::Para(callout("Good to know", "Everything on the commons shelf is shared. If you break it, tell the steward and we will fix it together.", 0xE6F0FA, 0x156082)));
    b.push(Block::Para(styled("Shared equipment", "Heading2")));
    b.push(Block::Para(para("The table below lists what the membership owns together and who keeps each item in working order.")));
    let rows = [
        ["Equipment", "Location", "Steward", "Booking"],
        ["Etching press", "Back room", "Mara O.", "Sign-up sheet"],
        ["Kiln (cone 10)", "Yard shed", "Theo P.", "48 h notice"],
        ["Large-format printer", "Office", "Ines R.", "Calendar"],
        ["Light table", "North windows", "Anyone", "First come"],
    ];
    let mut t = Table::new(rows.len(), 4, 468.0);
    t.props.style = Some("GridTable4AccentBlue".into());
    for (r, row) in rows.iter().enumerate() {
        for (c, txt) in row.iter().enumerate() {
            if let Some(cell) = t.rows.get_mut(r).and_then(|x| x.cells.get_mut(c)) {
                cell.blocks = vec![para_block(para(txt))];
            }
        }
    }
    if let Some(r) = t.rows.first_mut() {
        r.props.header = true;
    }
    b.push(Block::Table(t));
    b.push(Block::Para(styled("Opening the studio", "Heading2")));
    for s in [
        "Switch on the main breaker by the door.",
        "Open both skylights unless it is raining.",
        "Start the kettle. This step is not optional.",
        "Check the booking sheet for the kiln and press.",
    ] {
        let mut p = para(s).styled("ListParagraph");
        p.props.numbering = Some(NumRef { num: steps, level: 0 });
        b.push(Block::Para(p));
    }
    b.push(Block::Para(styled("Membership", "Heading1")));
    let mut m = para("Membership is ");
    add(&mut m, "pay what you can", CharProps { bold: Some(true), color: Some(TextColor::Rgb(Rgb(0x15, 0x60, 0x82))), ..Default::default() });
    add(
        &mut m,
        ", reviewed every season. New members shadow a regular for their first two visits, and everyone takes one cleaning shift a month. If you have never made anything before, you are exactly who we hoped would show up.",
        CharProps::default(),
    );
    b.push(Block::Para(m));
    let mut h = para("Questions go to the front desk, or to the notice board by the sink. ");
    add(
        &mut h,
        "Visit the community board",
        CharProps { style: Some("Hyperlink".into()), link: Some("https://getartcraft.com/".into()), ..Default::default() },
    );
    add(&mut h, " for events.", CharProps::default());
    b.push(Block::Para(h));
    d.body = b.into_iter().map(std::sync::Arc::new).collect();
    // Footer: centred page number.
    let mut f = Paragraph::new().styled("Footer");
    f.props.align = Some(Align::Center);
    let _ = f.insert_object(
        0,
        InlineObject::Field { instr: "PAGE".into(), result: "1".into(), locked: false, dirty: false, code: false, form: String::new() },
        &CharProps::default(),
    );
    let fid = d.add_part(PartKind::Footer, vec![para_block(f)]);
    d.last_section.footers.default = Some(fid);
    let mut hd = styled("The Open Studio Handbook\t\tSpring edition", "Header");
    hd.props.borders = Some(Borders {
        bottom: Some(Border { style: BorderStyle::Single, width: 0.5, color: Some(Rgb(0xBF, 0xBF, 0xBF)), space: 4.0 }),
        ..Default::default()
    });
    let hid = d.add_part(PartKind::Header, vec![para_block(hd)]);
    d.last_section.headers.default = Some(hid);
    d
}

// ---- shared building blocks ------------------------------------------------------------------------------

/// Text width of the default page, points (Letter with one-inch margins).
const TEXT_W: f32 = 468.0;

fn rgb(hex: u32) -> Rgb {
    Rgb((hex >> 16) as u8, (hex >> 8) as u8, hex as u8)
}

/// Character formatting: size in points, colour, bold.
fn fmt(size: f32, hex: u32, is_bold: bool) -> CharProps {
    CharProps { size: Some(size), color: Some(TextColor::Rgb(rgb(hex))), bold: is_bold.then_some(true), ..Default::default() }
}

/// A paragraph that is one run of formatted text.
fn run_para(text: &str, props: CharProps) -> Paragraph {
    let mut p = Paragraph::new();
    add(&mut p, text, props);
    p
}

fn spaced(mut p: Paragraph, before: f32, after: f32) -> Paragraph {
    p.props.space_before = Some(before);
    p.props.space_after = Some(after);
    p
}

fn aligned(mut p: Paragraph, a: Align) -> Paragraph {
    p.props.align = Some(a);
    p
}

fn line_border(hex: u32, width: f32, space: f32) -> Border {
    Border { style: BorderStyle::Single, width, color: Some(rgb(hex)), space }
}

/// A hairline under the paragraph.
fn rule_below(mut p: Paragraph, hex: u32, width: f32) -> Paragraph {
    p.props.borders = Some(Borders { bottom: Some(line_border(hex, width, 4.0)), ..Default::default() });
    p
}

/// A small, coloured, upper-case label that opens a section ("EXPERIENCE", "SCOPE").
fn label(text: &str, hex: u32) -> Paragraph {
    let props = CharProps { size: Some(9.5), color: Some(TextColor::Rgb(rgb(hex))), bold: Some(true), caps: Some(true), spacing: Some(1.2), ..Default::default() };
    let mut p = spaced(run_para(text, props), 14.0, 4.0);
    p.props.keep_next = Some(true);
    rule_below(p, hex, 0.75)
}

/// A shaded note with a coloured bar on its left edge.
fn callout(title: &str, text: &str, fill: u32, bar: u32) -> Paragraph {
    let mut p = Paragraph::new();
    if !title.is_empty() {
        add(&mut p, &format!("{title}  "), fmt(10.5, bar, true));
    }
    add(&mut p, text, CharProps::default());
    p.props.shading = Some(rgb(fill));
    p.props.borders = Some(Borders {
        left: Some(Border { style: BorderStyle::Thick, width: 3.0, color: Some(rgb(bar)), space: 8.0 }),
        top: Some(line_border(fill, 0.5, 6.0)),
        bottom: Some(line_border(fill, 0.5, 6.0)),
        right: Some(line_border(fill, 0.5, 8.0)),
        ..Default::default()
    });
    p.props.indent_left = Some(10.0);
    p.props.indent_right = Some(8.0);
    spaced(p, 10.0, 10.0)
}

/// A full-width coloured banner: large title and a quieter line under it, on a solid fill.
fn banner(title: &str, subtitle: &str, fill: u32) -> Vec<Block> {
    let edge = Borders::box_(line_border(fill, 0.5, 14.0));
    let mut head = run_para(title, fmt(30.0, 0xFFFFFF, true));
    head.props.shading = Some(rgb(fill));
    head.props.borders = Some(Borders { bottom: None, ..edge });
    head.props.indent_left = Some(14.0);
    head.props.indent_right = Some(14.0);
    head.props.space_before = Some(0.0);
    head.props.space_after = Some(0.0);
    head.props.keep_next = Some(true);
    let mut sub = run_para(subtitle, fmt(12.5, 0xDCE6F5, false));
    sub.props.shading = Some(rgb(fill));
    sub.props.borders = Some(Borders { top: None, ..edge });
    sub.props.indent_left = Some(14.0);
    sub.props.indent_right = Some(14.0);
    sub.props.space_before = Some(0.0);
    sub.props.space_after = Some(14.0);
    vec![Block::Para(head), Block::Para(sub)]
}

/// A section heading in the template's colour (still a real Heading style, so it shows in Navigation).
fn heading(text: &str, level: u8, hex: u32) -> Paragraph {
    let style = if level == 1 { "Heading1" } else { "Heading2" };
    let size = if level == 1 { 17.0 } else { 13.0 };
    let mut p = Paragraph::new().styled(style);
    add(&mut p, text, CharProps { size: Some(size), color: Some(TextColor::Rgb(rgb(hex))), bold: Some(true), ..Default::default() });
    p
}

/// Bullet and numbered list ids for a document.
fn lists(d: &mut Document) -> (u32, u32) {
    let mut num = (*d.numbering).clone();
    let bullets = num.add_list(ListKind::Bullet);
    let steps = num.add_list(ListKind::Numbered);
    d.numbering = Arc::new(num);
    (bullets, steps)
}

fn item(list: u32, lead: &str, rest: &str) -> Block {
    let mut p = Paragraph::new().styled("ListParagraph");
    if !lead.is_empty() {
        add(&mut p, lead, bold());
    }
    add(&mut p, rest, CharProps::default());
    p.props.numbering = Some(NumRef { num: list, level: 0 });
    Block::Para(p)
}

fn body_text(text: &str) -> Block {
    Block::Para(spaced(para(text), 0.0, 8.0))
}

/// A table of text rows. `widths` are the column widths in points; `right` lists columns whose text is right-aligned.
/// The first row is the header.
fn grid(rows: &[Vec<&str>], widths: &[f32], style: &str, right: &[usize]) -> Table {
    let mut t = Table::new(rows.len().max(1), widths.len().max(1), widths.iter().sum::<f32>());
    t.props.style = Some(style.into());
    t.props.cell_margins = Some([3.0, 6.0, 3.0, 6.0]);
    t.grid = widths.to_vec();
    for (r, row) in rows.iter().enumerate() {
        for (c, txt) in row.iter().enumerate() {
            let w = widths.get(c).copied();
            if let Some(cell) = t.rows.get_mut(r).and_then(|x| x.cells.get_mut(c)) {
                cell.props.width = w;
                let mut p = para(txt);
                if right.contains(&c) {
                    p.props.align = Some(Align::Right);
                }
                cell.blocks = vec![para_block(p)];
            }
        }
    }
    if let Some(r) = t.rows.first_mut() {
        r.props.header = true;
    }
    t
}

/// Replace one cell's text with formatted text.
fn set_cell(t: &mut Table, r: usize, c: usize, text: &str, props: CharProps, a: Option<Align>) {
    if let Some(cell) = t.rows.get_mut(r).and_then(|x| x.cells.get_mut(c)) {
        let mut p = run_para(text, props);
        p.props.align = a;
        cell.blocks = vec![para_block(p)];
    }
}

fn shade_row(t: &mut Table, r: usize, hex: u32) {
    if let Some(row) = t.rows.get_mut(r) {
        for cell in &mut row.cells {
            cell.props.shading = Some(rgb(hex));
        }
    }
}

/// A table with no lines, for layout (details beside details); text is given per cell as (small label, value).
fn details(pairs: &[(&str, &str)], cols: usize, hex: u32) -> Table {
    let cols = cols.max(1);
    let rows = pairs.len().div_ceil(cols);
    let w = TEXT_W / cols as f32;
    let mut t = Table::new(rows.max(1), cols, TEXT_W);
    t.props.style = Some("TableNormal".into());
    t.props.cell_margins = Some([4.0, 0.0, 4.0, 8.0]);
    t.grid = vec![w; cols];
    for (i, (k, v)) in pairs.iter().enumerate() {
        if let Some(cell) = t.rows.get_mut(i / cols).and_then(|x| x.cells.get_mut(i % cols)) {
            cell.props.width = Some(w);
            let mut small = run_para(k, CharProps { size: Some(8.5), color: Some(TextColor::Rgb(rgb(hex))), bold: Some(true), caps: Some(true), ..Default::default() });
            small.props.space_after = Some(0.0);
            let mut value = run_para(v, CharProps { size: Some(11.5), ..Default::default() });
            value.props.space_after = Some(0.0);
            cell.blocks = vec![para_block(small), para_block(value)];
        }
    }
    t
}

fn finish(d: &mut Document, blocks: Vec<Block>) {
    d.body = blocks.into_iter().map(Arc::new).collect();
}

/// "Page 1 of 4" centred in the footer, and a running header with a hairline under it.
fn header_footer(d: &mut Document, left: &str, right: &str, hex: u32) {
    let mut f = Paragraph::new().styled("Footer");
    add(&mut f, "Page ", fmt(9.0, 0x667085, false));
    let grey = CharProps { size: Some(9.0), color: Some(TextColor::Rgb(rgb(0x667085))), ..Default::default() };
    let _ = f.insert_object(f.len(), InlineObject::Field { instr: "PAGE".into(), result: "1".into(), locked: false, dirty: false, code: false, form: String::new() }, &grey);
    add(&mut f, " of ", fmt(9.0, 0x667085, false));
    let _ = f.insert_object(f.len(), InlineObject::Field { instr: "NUMPAGES".into(), result: "1".into(), locked: false, dirty: false, code: false, form: String::new() }, &grey);
    f.props.align = Some(Align::Center);
    let fid = d.add_part(PartKind::Footer, vec![para_block(f)]);
    d.last_section.footers.default = Some(fid);
    let mut h = styled(&format!("{left}\t\t{right}"), "Header");
    h.props.borders = Some(Borders { bottom: Some(line_border(hex, 0.75, 4.0)), ..Default::default() });
    let hid = d.add_part(PartKind::Header, vec![para_block(h)]);
    d.last_section.headers.default = Some(hid);
}

fn date_today() -> String {
    crate::cmd::insert::format_date("MMMM d, yyyy")
}

// ---- the templates -------------------------------------------------------------------------------------------

/// A block-style letter on a quiet letterhead.
pub fn letter() -> Document {
    let mut d = Document::new();
    let accent = 0x1F3A5F;
    let b = vec![
        Block::Para(spaced(run_para("Your Name", fmt(26.0, accent, true)), 0.0, 0.0)),
        Block::Para(rule_below(spaced(run_para("123 Your Street · City, ST 00000 · you@example.com · (555) 010-0100", fmt(9.5, 0x667085, false)), 0.0, 22.0), accent, 1.5)),
        Block::Para(spaced(para(&date_today()), 0.0, 18.0)),
        Block::Para(spaced(run_para("Recipient Name", bold()), 0.0, 0.0)),
        Block::Para(spaced(para("Title, Company"), 0.0, 0.0)),
        Block::Para(spaced(para("Street Address · City, ST 00000"), 0.0, 18.0)),
        Block::Para(spaced(run_para("Re: Subject of your letter", bold()), 0.0, 12.0)),
        Block::Para(spaced(para("Dear Recipient,"), 0.0, 10.0)),
        body_text("Open with one sentence that says why you are writing. Keep each paragraph short and specific, and put the most important point first so it is read even if nothing else is."),
        body_text("Use the middle of the letter for the detail: what happened, what you are asking for, and any dates or figures the reader needs. One idea per paragraph reads better than one long block."),
        body_text("Close with what you would like to happen next and when, and thank the reader for their time."),
        Block::Para(spaced(para("Sincerely,"), 6.0, 34.0)),
        Block::Para(spaced(run_para("Your Name", bold()), 0.0, 0.0)),
        Block::Para(spaced(run_para("Your title", fmt(10.0, 0x667085, false)), 0.0, 0.0)),
    ];
    finish(&mut d, b);
    d
}

/// A cover letter for a job application.
pub fn cover_letter() -> Document {
    let mut d = Document::new();
    let accent = 0x0E7C7B;
    let mut b = vec![
        Block::Para(spaced(run_para("Alex Rivera", fmt(28.0, accent, true)), 0.0, 0.0)),
        Block::Para(rule_below(spaced(run_para("Product Designer  ·  alex@example.com  ·  portfolio.example.com  ·  (555) 010-0100", fmt(9.5, 0x667085, false)), 0.0, 22.0), accent, 1.5)),
        Block::Para(spaced(para(&date_today()), 0.0, 14.0)),
        Block::Para(spaced(run_para("Hiring Manager", bold()), 0.0, 0.0)),
        Block::Para(spaced(para("Company Name"), 0.0, 14.0)),
        Block::Para(spaced(para("Dear Hiring Manager,"), 0.0, 10.0)),
    ];
    let mut opening = para("I am excited to apply for the ");
    add(&mut opening, "Product Designer", bold());
    add(&mut opening, " role at Company Name. For the past five years I have designed products people use every day, and the way your team approaches ___ is exactly the kind of work I want to do next.", CharProps::default());
    b.push(Block::Para(spaced(opening, 0.0, 8.0)));
    b.push(body_text("In my current role I led the redesign of a checkout flow that raised conversion by 18% and cut support tickets by a third. I work closely with engineers from the first sketch, test early with real users, and keep a record of why each decision was made."));
    b.push(Block::Para(callout("Highlights", "Led a team of four designers · Shipped 12 releases in a year · Built the design system used by 30 engineers", 0xE6F4F3, accent)));
    b.push(body_text("I would welcome the chance to talk about how I can help. Thank you for your time and consideration."));
    b.push(Block::Para(spaced(para("Warm regards,"), 6.0, 30.0)));
    b.push(Block::Para(spaced(run_para("Alex Rivera", bold()), 0.0, 0.0)));
    finish(&mut d, b);
    d
}

/// A one-page résumé.
pub fn resume() -> Document {
    let mut d = Document::new();
    let accent = 0x0E7C7B;
    let (bullets, _) = lists(&mut d);
    let dates = |what: &str, when: &str, place: &str| -> Vec<Block> {
        let mut p = run_para(what, fmt(11.5, 0x1B1B1B, true));
        p.props.tabs = Some(vec![TabStop { pos: TEXT_W, align: TabAlign::Right, leader: TabLeader::None }]);
        add(&mut p, &format!("\t{when}"), fmt(10.0, 0x667085, false));
        p.props.keep_next = Some(true);
        let sub = spaced(run_para(place, CharProps { size: Some(10.0), italic: Some(true), color: Some(TextColor::Rgb(rgb(0x667085))), ..Default::default() }), 0.0, 3.0);
        vec![Block::Para(spaced(p, 6.0, 0.0)), Block::Para(sub)]
    };
    let mut b = vec![
        Block::Para(spaced(run_para("Alex Rivera", fmt(30.0, accent, true)), 0.0, 0.0)),
        Block::Para(spaced(run_para("Illustrator & Art Director", fmt(13.0, 0x444444, false)), 0.0, 4.0)),
        Block::Para(spaced(run_para("alex@example.com  ·  portfolio.example.com  ·  Portland, OR  ·  (555) 010-0100", fmt(9.5, 0x667085, false)), 0.0, 4.0)),
        Block::Para(label("Profile", accent)),
        Block::Para(spaced(para("Illustrator with eight years of experience in editorial and book work. Known for warm, precise ink and gouache pieces delivered on schedule, and for leading small teams from brief to print."), 0.0, 4.0)),
        Block::Para(label("Experience", accent)),
    ];
    b.extend(dates("Lead Illustrator, Harbor Books", "2021 – present", "Portland, OR"));
    b.push(item(bullets, "", "Directed the art for 14 titles, from first thumbnails to final plates."));
    b.push(item(bullets, "", "Cut turnaround on cover art from six weeks to three by standardising briefs."));
    b.extend(dates("Freelance Illustrator", "2016 – 2021", "Remote"));
    b.push(item(bullets, "", "Worked with 30+ clients across publishing, packaging and editorial."));
    b.push(Block::Para(label("Education", accent)));
    b.extend(dates("BFA Illustration, Coastal College of Art", "2016", "Summa cum laude"));
    b.push(Block::Para(label("Skills", accent)));
    b.push(Block::Para(spaced(para("Ink · Gouache · Digital painting · Book layout · Lettering · Art direction · Client briefs"), 0.0, 4.0)));
    finish(&mut d, b);
    d
}

/// A report with a cover banner, summary, findings table and recommendations.
pub fn report() -> Document {
    let mut d = Document::new();
    let accent = 0x1E2A5E;
    let (_, steps) = lists(&mut d);
    let mut b = vec![Block::Para(spaced(para(""), 0.0, 60.0))];
    b.extend(banner("Report Title", "A short line that says what this report covers", accent));
    b.push(Block::Para(spaced(para(""), 0.0, 6.0)));
    b.push(Block::Table(details(&[("Prepared by", "Your name"), ("Date", "Month day, year"), ("Version", "1.0"), ("Audience", "Leadership team")], 2, accent)));
    b.push(Block::Para(spaced(callout("Summary", "State the main finding and the decision you need in two or three sentences. Readers who stop here should still know what to do.", 0xE8ECF8, accent), 30.0, 6.0)));
    let mut h = heading("1  Background", 1, accent);
    h.props.page_break_before = Some(true);
    b.push(Block::Para(h));
    b.push(body_text("Describe the context and the question this report answers. Say what was looked at, over what period, and how the information was gathered."));
    b.push(Block::Para(heading("2  Findings", 1, accent)));
    b.push(Block::Para(heading("2.1  Headline results", 2, accent)));
    b.push(body_text("Explain the evidence in plain language. The table below shows the figures behind the main points."));
    let rows = vec![
        vec!["Measure", "Last quarter", "This quarter", "Change"],
        vec!["Active customers", "1,240", "1,610", "+30%"],
        vec!["Average order", "$48", "$53", "+10%"],
        vec!["Support tickets", "420", "310", "−26%"],
        vec!["Net promoter score", "41", "52", "+11"],
    ];
    let mut t = grid(&rows, &[168.0, 100.0, 100.0, 100.0], "GridTable4AccentBlue", &[1, 2, 3]);
    for r in 1..rows.len() {
        set_cell(&mut t, r, 3, rows[r][3], fmt(11.0, if rows[r][3].starts_with('−') { 0xB42318 } else { 0x067647 }, true), Some(Align::Right));
    }
    b.push(Block::Table(t));
    b.push(Block::Para(spaced(run_para("Table 1. Key measures, quarter on quarter", CharProps { size: Some(9.0), italic: Some(true), color: Some(TextColor::Rgb(rgb(0x667085))), ..Default::default() }), 4.0, 10.0)));
    b.push(Block::Para(heading("2.2  What is behind the numbers", 2, accent)));
    b.push(body_text("Explain what drove the change, what surprised you, and what you could not measure."));
    b.push(Block::Para(heading("3  Recommendations", 1, accent)));
    b.push(item(steps, "Act first on the biggest lever. ", "Say who does it and by when."));
    b.push(item(steps, "Fix the weakest measure. ", "Name the owner and the target."));
    b.push(item(steps, "Review in 90 days. ", "Agree now what success looks like."));
    b.push(Block::Para(heading("Appendix", 1, accent)));
    b.push(body_text("Put method notes, full tables and sources here."));
    finish(&mut d, b);
    header_footer(&mut d, "Report Title", "Confidential", accent);
    d
}

/// A business proposal for a client.
pub fn proposal() -> Document {
    let mut d = Document::new();
    let accent = 0x0B5D4B;
    let (bullets, steps) = lists(&mut d);
    let mut b = banner("Project Proposal", "Prepared for Client Company · Submitted by Your Company", accent);
    b.push(Block::Table(details(&[("Prepared for", "Client name"), ("Date", "Month day, year"), ("Valid until", "30 days from date"), ("Reference", "PRO-001")], 4, accent)));
    b.push(Block::Para(label("Overview", accent)));
    b.push(body_text("In a few sentences: what the client needs, what you propose, and the result they can expect. Write for someone who will read only this paragraph before deciding whether to read on."));
    b.push(Block::Para(label("The problem", accent)));
    b.push(body_text("Describe the situation in the client's own words and the cost of leaving it as it is."));
    b.push(Block::Para(label("Our approach", accent)));
    b.push(item(steps, "Discover. ", "Interviews and a review of current systems."));
    b.push(item(steps, "Design. ", "A plan and prototype you can test before we build."));
    b.push(item(steps, "Deliver. ", "Build, train your team and hand over."));
    b.push(Block::Para(label("Deliverables", accent)));
    for text in ["A written findings report with prioritised recommendations", "A working prototype and test results", "Final build with documentation and handover"] {
        b.push(item(bullets, "", text));
    }
    b.push(Block::Para(label("Timeline", accent)));
    let phases = vec![vec!["Phase", "Weeks", "Outcome"], vec!["Discover", "1 – 2", "Findings report"], vec!["Design", "3 – 5", "Approved prototype"], vec!["Deliver", "6 – 10", "Live system and handover"]];
    b.push(Block::Table(grid(&phases, &[110.0, 80.0, 278.0], "GridTable4AccentGreen", &[])));
    b.push(Block::Para(label("Investment", accent)));
    let costs = vec![vec!["Item", "Qty", "Rate", "Amount"], vec!["Discovery workshop", "1", "$2,400", "$2,400"], vec!["Design sprint", "3 weeks", "$4,000", "$12,000"], vec!["Build and handover", "5 weeks", "$4,500", "$22,500"], vec!["Total", "", "", "$36,900"]];
    let mut t = grid(&costs, &[218.0, 80.0, 80.0, 90.0], "GridTable4AccentGreen", &[1, 2, 3]);
    set_cell(&mut t, 4, 0, "Total", fmt(11.5, accent, true), None);
    set_cell(&mut t, 4, 3, "$36,900", fmt(11.5, accent, true), Some(Align::Right));
    shade_row(&mut t, 4, 0xE3F2EE);
    b.push(Block::Table(t));
    b.push(Block::Para(callout("Terms", "50% on acceptance, 50% on delivery. Payment within 14 days of invoice. Prices exclude tax.", 0xE3F2EE, accent)));
    b.push(Block::Para(label("Next steps", accent)));
    b.push(body_text("To accept, sign below and return a copy. We will confirm a start date within two working days."));
    let mut sign = para("Client signature\t");
    sign.props.tabs = Some(vec![TabStop { pos: 220.0, align: TabAlign::Left, leader: TabLeader::Underscore }]);
    add(&mut sign, "   Date\t", CharProps::default());
    sign.props.tabs = Some(vec![TabStop { pos: 250.0, align: TabAlign::Left, leader: TabLeader::Underscore }, TabStop { pos: 468.0, align: TabAlign::Left, leader: TabLeader::Underscore }]);
    b.push(Block::Para(spaced(sign, 24.0, 0.0)));
    finish(&mut d, b);
    header_footer(&mut d, "Project Proposal", "Your Company", accent);
    d
}

/// A startup one-page pitch: problem, solution, market, traction, team and the ask.
pub fn pitch() -> Document {
    let mut d = Document::new();
    let accent = 0x5B2A86;
    let (bullets, _) = lists(&mut d);
    let mut b = banner("Startup Name", "One sentence that says what you do and for whom", accent);
    // Four headline numbers in a shaded strip.
    let mut stats = grid(&[vec!["$2.4M", "18,000", "42%", "11 mo"], vec!["ARR", "Active users", "Monthly growth", "Runway"]], &[117.0, 117.0, 117.0, 117.0], "TableNormal", &[]);
    for c in 0..4 {
        let (big, small) = (["$2.4M", "18,000", "42%", "11 mo"][c], ["ARR", "ACTIVE USERS", "MONTHLY GROWTH", "RUNWAY"][c]);
        set_cell(&mut stats, 0, c, big, fmt(22.0, accent, true), Some(Align::Center));
        set_cell(&mut stats, 1, c, small, CharProps { size: Some(8.5), color: Some(TextColor::Rgb(rgb(0x667085))), bold: Some(true), ..Default::default() }, Some(Align::Center));
    }
    shade_row(&mut stats, 0, 0xF1E9F8);
    shade_row(&mut stats, 1, 0xF1E9F8);
    if let Some(r) = stats.rows.first_mut() {
        r.props.header = false;
    }
    b.push(Block::Table(stats));
    b.push(Block::Para(label("The problem", accent)));
    b.push(body_text("Who has the problem, how often, and what it costs them today. One concrete example is worth a paragraph of statistics."));
    b.push(Block::Para(label("Our solution", accent)));
    b.push(body_text("What you built and why it is better. Say what a customer does in the first five minutes."));
    b.push(item(bullets, "Fast: ", "set up in minutes, no training."));
    b.push(item(bullets, "Clear: ", "one price, no surprises."));
    b.push(item(bullets, "Built to grow: ", "from one seat to a whole company."));
    b.push(Block::Para(label("Market", accent)));
    let market = vec![vec!["Segment", "Size", "Our share"], vec!["Total market", "$18B", "—"], vec!["Serviceable market", "$3.2B", "—"], vec!["Year-three target", "$96M", "3%"]];
    b.push(Block::Table(grid(&market, &[218.0, 125.0, 125.0], "GridTable4AccentPurple", &[1, 2])));
    b.push(Block::Para(label("Business model", accent)));
    b.push(body_text("How you make money, your average revenue per customer, and the margin you expect at scale."));
    b.push(Block::Para(label("Team", accent)));
    let team = vec![vec!["Name", "Role", "Background"], vec!["Jordan Lee", "CEO", "Ten years in logistics software"], vec!["Sam Patel", "CTO", "Built payments infrastructure at scale"], vec!["Riley Chen", "Head of Growth", "Grew two startups past 100k users"]];
    b.push(Block::Table(grid(&team, &[118.0, 110.0, 240.0], "GridTable4AccentPurple", &[])));
    b.push(Block::Para(callout("The ask", "Raising $3M seed to extend runway to 24 months, hire six engineers and open two new markets.", 0xF1E9F8, accent)));
    finish(&mut d, b);
    header_footer(&mut d, "Startup Name", "Seed round · Confidential", accent);
    d
}

/// Meeting notes: details, agenda, discussion, decisions and an action table.
pub fn meeting() -> Document {
    let mut d = Document::new();
    let accent = 0x1D4ED8;
    let (bullets, steps) = lists(&mut d);
    let mut b = vec![
        Block::Para(spaced(run_para("Meeting Notes", fmt(28.0, accent, true)), 0.0, 0.0)),
        Block::Para(rule_below(spaced(run_para("Weekly team sync", fmt(13.0, 0x444444, false)), 0.0, 12.0), accent, 1.5)),
        Block::Table(details(&[("Date", "Month day, year"), ("Time", "10:00 – 10:45"), ("Location", "Room 2 / video call"), ("Facilitator", "Name"), ("Notes by", "Name"), ("Next meeting", "Date")], 3, accent)),
        Block::Para(label("Attendees", accent)),
        Block::Para(spaced(para("Name, Name, Name, Name  ·  Absent: Name"), 0.0, 4.0)),
        Block::Para(label("Agenda", accent)),
        item(steps, "Last week's actions ", "(5 min)"),
        item(steps, "Project updates ", "(15 min)"),
        item(steps, "Blockers and decisions ", "(15 min)"),
        item(steps, "Any other business ", "(5 min)"),
        Block::Para(label("Discussion", accent)),
        Block::Para(heading("Project updates", 2, accent)),
        item(bullets, "", "Key point and who raised it."),
        item(bullets, "", "Key point and who raised it."),
        Block::Para(heading("Blockers", 2, accent)),
        item(bullets, "", "What is stuck, and what is needed to unblock it."),
        Block::Para(callout("Decisions", "Write each decision as a sentence a newcomer could act on, with who made it.", 0xE7EEFC, accent)),
        Block::Para(label("Action items", accent)),
    ];
    let actions = vec![vec!["Action", "Owner", "Due", "Status"], vec!["Describe the task", "Name", "Fri", "Open"], vec!["Describe the task", "Name", "Next sync", "Open"], vec!["Describe the task", "Name", "Next sync", "Open"]];
    b.push(Block::Table(grid(&actions, &[228.0, 90.0, 80.0, 70.0], "GridTable4AccentBlue", &[])));
    finish(&mut d, b);
    d
}

/// A project plan: goal, milestones, owners and risks.
pub fn project_plan() -> Document {
    let mut d = Document::new();
    let accent = 0xC2410C;
    let (bullets, _) = lists(&mut d);
    let mut b = banner("Project Plan", "Name of the project · Version 1 · Owner: Your name", accent);
    b.push(Block::Para(label("Goal", accent)));
    b.push(body_text("What will be true when this project is done, in one sentence, and how you will know."));
    b.push(Block::Para(label("Scope", accent)));
    b.push(item(bullets, "In: ", "what the project will deliver."));
    b.push(item(bullets, "Out: ", "what it will not, so nobody is surprised."));
    b.push(Block::Para(label("Milestones", accent)));
    let ms = vec![vec!["Milestone", "Owner", "Due", "Status"], vec!["Kick-off and brief agreed", "Name", "Week 1", "Done"], vec!["Design approved", "Name", "Week 3", "In progress"], vec!["Beta with ten customers", "Name", "Week 6", "Not started"], vec!["Public launch", "Name", "Week 8", "Not started"]];
    let mut t = grid(&ms, &[200.0, 90.0, 80.0, 98.0], "GridTable4AccentOrange", &[]);
    let status_colour = |s: &str| match s {
        "Done" => 0x067647,
        "In progress" => 0xB54708,
        _ => 0x667085,
    };
    for r in 1..ms.len() {
        set_cell(&mut t, r, 3, ms[r][3], fmt(11.0, status_colour(ms[r][3]), true), None);
    }
    b.push(Block::Table(t));
    b.push(Block::Para(label("Risks", accent)));
    let risks = vec![vec!["Risk", "Likelihood", "Impact", "What we will do"], vec!["Key person unavailable", "Low", "High", "Document handover; name a deputy"], vec!["Scope grows", "High", "Medium", "Change requests go through the owner"], vec!["Supplier delay", "Medium", "Medium", "Order early; keep a second supplier"]];
    b.push(Block::Table(grid(&risks, &[130.0, 70.0, 60.0, 208.0], "GridTable4AccentOrange", &[])));
    b.push(Block::Para(callout("Communication", "Weekly update by email every Friday; a demo at the end of each milestone.", 0xFFEEE3, accent)));
    finish(&mut d, b);
    header_footer(&mut d, "Project Plan", "Name of the project", accent);
    d
}

/// An invoice with bill-to details, line items and totals.
pub fn invoice() -> Document {
    let mut d = Document::new();
    let accent = 0x1F2937;
    let gold = 0xB7791F;
    let mut title = run_para("Your Company", fmt(20.0, accent, true));
    title.props.tabs = Some(vec![TabStop { pos: TEXT_W, align: TabAlign::Right, leader: TabLeader::None }]);
    add(&mut title, "\tINVOICE", fmt(24.0, gold, true));
    let mut b = vec![
        Block::Para(rule_below(spaced(title, 0.0, 6.0), gold, 2.0)),
        Block::Para(spaced(run_para("123 Business Street · City, ST 00000 · billing@example.com", fmt(9.5, 0x667085, false)), 0.0, 14.0)),
        Block::Table(details(&[("Bill to", "Client Company, Attn: Name"), ("Invoice no.", "INV-0001"), ("Issue date", "Month day, year"), ("Due date", "Net 14 days")], 4, gold)),
        Block::Para(spaced(para(""), 0.0, 8.0)),
    ];
    let lines = vec![
        vec!["Description", "Qty", "Rate", "Amount"],
        vec!["Consulting — strategy workshop", "2", "$600.00", "$1,200.00"],
        vec!["Design — brand identity", "1", "$2,400.00", "$2,400.00"],
        vec!["Development — landing page", "20", "$95.00", "$1,900.00"],
        vec!["", "", "", ""],
    ];
    let mut t = grid(&lines, &[238.0, 50.0, 85.0, 95.0], "GridTable1Light", &[1, 2, 3]);
    if let Some(row) = t.rows.first_mut() {
        for cell in &mut row.cells {
            cell.props.shading = Some(rgb(accent));
        }
    }
    for (c, text) in ["Description", "Qty", "Rate", "Amount"].iter().enumerate() {
        set_cell(&mut t, 0, c, text, fmt(10.5, 0xFFFFFF, true), if c == 0 { None } else { Some(Align::Right) });
    }
    b.push(Block::Table(t));
    let totals = vec![vec!["Subtotal", "$5,500.00"], vec!["Tax (8%)", "$440.00"], vec!["Total due", "$5,940.00"]];
    let mut tt = grid(&totals, &[333.0, 135.0], "TableNormal", &[1]);
    if let Some(r) = tt.rows.first_mut() {
        r.props.header = false;
    }
    set_cell(&mut tt, 2, 0, "Total due", fmt(13.0, accent, true), Some(Align::Right));
    set_cell(&mut tt, 2, 1, "$5,940.00", fmt(13.0, accent, true), Some(Align::Right));
    for r in 0..2 {
        if let Some(row) = tt.rows.get_mut(r) {
            if let Some(cell) = row.cells.first_mut() {
                for blk in cell.blocks.iter_mut() {
                    if let Block::Para(p) = Arc::make_mut(blk) {
                        p.props.align = Some(Align::Right);
                    }
                }
            }
        }
    }
    shade_row(&mut tt, 2, 0xFBF3E1);
    b.push(Block::Table(tt));
    b.push(Block::Para(label("Payment", gold)));
    b.push(body_text("Bank transfer to Your Company · Account 00000000 · Sort code 00-00-00. Please quote the invoice number. Late payments incur 1.5% interest per month."));
    b.push(Block::Para(spaced(run_para("Thank you for your business.", CharProps { size: Some(11.0), italic: Some(true), color: Some(TextColor::Rgb(rgb(gold))), ..Default::default() }), 14.0, 0.0)));
    finish(&mut d, b);
    d
}

/// A press release.
pub fn press_release() -> Document {
    let d = Document::new();
    let accent = 0xB42318;
    let b = vec![
        Block::Para(rule_below(spaced(run_para("FOR IMMEDIATE RELEASE", CharProps { size: Some(10.0), color: Some(TextColor::Rgb(rgb(accent))), bold: Some(true), spacing: Some(1.5), ..Default::default() }), 0.0, 14.0), accent, 1.5)),
        Block::Para(spaced(run_para("Company Announces Headline That Tells the Story in One Line", fmt(25.0, 0x1B1B1B, true)), 0.0, 6.0)),
        Block::Para(spaced(run_para("A second line that adds the detail: what, who, and why it matters now", CharProps { size: Some(13.0), italic: Some(true), color: Some(TextColor::Rgb(rgb(0x555555))), ..Default::default() }), 0.0, 14.0)),
        {
            let mut p = run_para("CITY, State — Month day, year — ", fmt(11.5, 0x1B1B1B, true));
            add(&mut p, "Open with the news in one sentence: who is announcing what, and when it is available. Everything after this answers the questions a reader will have next.", CharProps::default());
            Block::Para(spaced(p, 0.0, 8.0))
        },
        body_text("Give the background in a short paragraph: the problem, the numbers that show its size, and how this announcement addresses it."),
        Block::Para(callout("", "“Add a quote from a named person here. It should sound like something a human would say, and it should say why this matters.” — Name, Title", 0xFDEBE9, accent)),
        body_text("Say how readers can get it, try it or take part, with a date and a link."),
        Block::Para(label("About Company", accent)),
        body_text("Two or three sentences about the organisation: what it does, when it was founded, and where it works."),
        Block::Para(label("Media contact", accent)),
        Block::Para(spaced(para("Name · Title · press@example.com · (555) 010-0100"), 0.0, 14.0)),
        Block::Para(aligned(run_para("# # #", fmt(11.0, 0x667085, true)), Align::Center)),
    ];
    let mut d2 = d;
    finish(&mut d2, b);
    d2
}

/// An internal memo.
pub fn memo() -> Document {
    let mut d = Document::new();
    let accent = 0x334155;
    let (bullets, _) = lists(&mut d);
    let b = vec![
        Block::Para(spaced(run_para("MEMORANDUM", CharProps { size: Some(24.0), color: Some(TextColor::Rgb(rgb(accent))), bold: Some(true), spacing: Some(3.0), ..Default::default() }), 0.0, 8.0)),
        Block::Table(details(&[("To", "All staff"), ("From", "Your name"), ("Date", "Month day, year"), ("Subject", "What this memo is about")], 2, accent)),
        Block::Para(rule_below(spaced(para(""), 0.0, 6.0), accent, 1.5)),
        Block::Para(spaced(run_para("Purpose", bold()), 10.0, 2.0)),
        body_text("State the reason for the memo and the action you need in the first two sentences."),
        Block::Para(spaced(run_para("Background", bold()), 6.0, 2.0)),
        body_text("Give only the context the reader needs to understand the request."),
        Block::Para(spaced(run_para("What happens next", bold()), 6.0, 2.0)),
        item(bullets, "By Friday: ", "who does what."),
        item(bullets, "By month end: ", "what will be different."),
        Block::Para(callout("Action needed", "Reply to this memo by Friday to confirm you have read it.", 0xEEF1F5, accent)),
    ];
    let mut d2 = d;
    finish(&mut d2, b);
    d2
}

/// A weekly planner with goals, a day-by-day table and a habit list.
pub fn planner() -> Document {
    let mut d = Document::new();
    let accent = 0x0F766E;
    let mut b = vec![
        Block::Para(spaced(run_para("Weekly Planner", fmt(28.0, accent, true)), 0.0, 0.0)),
        Block::Para(rule_below(spaced(run_para("Week of  ____ / ____ / ______", fmt(12.0, 0x444444, false)), 0.0, 12.0), accent, 1.5)),
        Block::Para(label("Top three goals", accent)),
    ];
    for n in ["1", "2", "3"] {
        let mut p = run_para(&format!("{n}.  "), fmt(12.0, accent, true));
        add(&mut p, "______________________________________________________________", fmt(12.0, 0xB6BCC6, false));
        b.push(Block::Para(spaced(p, 2.0, 2.0)));
    }
    b.push(Block::Para(label("The week", accent)));
    let days = vec![
        vec!["Day", "Focus", "Done"],
        vec!["Monday", "", "[  ]"],
        vec!["Tuesday", "", "[  ]"],
        vec!["Wednesday", "", "[  ]"],
        vec!["Thursday", "", "[  ]"],
        vec!["Friday", "", "[  ]"],
        vec!["Weekend", "", "[  ]"],
    ];
    let mut t = grid(&days, &[100.0, 320.0, 48.0], "PlainTable1", &[]);
    for r in 1..days.len() {
        set_cell(&mut t, r, 0, days[r][0], fmt(11.5, accent, true), None);
        set_cell(&mut t, r, 2, "[  ]", fmt(11.5, accent, true), Some(Align::Center));
        if let Some(row) = t.rows.get_mut(r) {
            row.props.height = Some(34.0);
        }
    }
    b.push(Block::Table(t));
    b.push(Block::Para(label("Habits", accent)));
    for h in ["Move for 30 minutes", "Read for 20 minutes", "Plan tomorrow tonight", "In bed by 11"] {
        let mut p = run_para("[  ]  ", fmt(11.5, accent, true));
        add(&mut p, h, CharProps::default());
        b.push(Block::Para(spaced(p, 1.0, 3.0)));
    }
    b.push(Block::Para(callout("Reflect", "What went well this week? What will you change next week?", 0xE3F4F2, accent)));
    finish(&mut d, b);
    d
}

#[cfg(test)]
mod tests {
    use super::*;

    fn all() -> Vec<(&'static str, Document)> {
        vec![
            ("sample", sample_document()),
            ("letter", letter()),
            ("cover", cover_letter()),
            ("resume", resume()),
            ("report", report()),
            ("proposal", proposal()),
            ("pitch", pitch()),
            ("meeting", meeting()),
            ("plan", project_plan()),
            ("invoice", invoice()),
            ("press", press_release()),
            ("memo", memo()),
            ("planner", planner()),
        ]
    }

    #[test]
    fn samples_are_valid() {
        for (name, d) in all() {
            assert!(d.word_count() > 20, "{name} has too little text");
            let l = inkwell_layout::layout(&d, &mut inkwell_layout::LayoutCache::new(), &Default::default());
            assert!(!l.pages.is_empty(), "{name} lays out to no pages");
        }
    }

    #[test]
    fn report_has_a_cover_then_more_pages() {
        let l = inkwell_layout::layout(&report(), &mut inkwell_layout::LayoutCache::new(), &Default::default());
        assert!(l.pages.len() >= 2);
    }
}
