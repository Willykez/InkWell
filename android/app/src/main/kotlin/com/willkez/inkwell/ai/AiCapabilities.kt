package com.willkez.inkwell.ai

/**
 * What the editor can and cannot create, told to the model before it writes, so it never invents a feature.
 *
 * The decision rules mirror a tool-selection step: work out what the user wants to see, pick the best tool the editor
 * really has, and if none fits say so plainly and offer the nearest thing, rather than faking it with text drawings or HTML.
 */
object AiCapabilities {

    val manifest = """
        EDITOR CAPABILITIES. This list is complete. Never produce anything outside it.

        Available:
        - Character formatting: **bold**, *italic*, __underline__, ~~strikethrough~~, ==highlight==, {c:C00000}colour{/c}, {sup}superscript{/sup}, {sub}subscript{/sub}
        - Links: {link:https://example.com|link text}
        - Paragraphs: # ## ### headings, > quote, - bullets, 1. numbers, ::: center / right / justify blocks, --- a horizontal rule, ::: pagebreak
        - Boxes: ::: callout [green|red|yellow|gray] (bordered, shaded) and ::: box (bordered)
        - Tables: | a | b | rows with a |---|---| separator after the header row (real tables, sized to their content)
        - Charts: a chart block (column, bar, line, area, pie, doughnut, scatter)
        - Diagrams: SmartArt, as a ::: smartart block (see below)
        - Page furniture: ::: header text, ::: footer text, ::: pagenumber [left|center|right]
        - Size and font for a stretch of text: {size:18}text{/size}, {font:Georgia}text{/font}
        - Table design, on one line just before the table: ::: table style=green header=1F4E9C headertext=FFFFFF band=EEF3FA align=center size=10 firstcol=bold total=bold borders=inside bordercolor=999999 borderwidth=0.5 banded=off
          (every key is optional; style is plain, light, blue, orange, green, purple, listblue, listorange, listgreen or listpurple; colours are 6-digit hex or a colour name)
        - Any other editor command, on one line: ::: do command.id {"param":"value"}
          Use only ids from <engine_commands> in the request, with the parameters listed there; the JSON must be valid and on one line.
          para.* and format.* lines apply to the paragraph you write next, so put them just before it. Examples:
          ::: do para.spacing {"before":12,"after":6}      ::: do para.lineSpacing {"value":1.5}      ::: do para.indents {"left":36}
          A table of contents: write the document title, then ::: do references.toc on its own line (it adds its own heading, "Contents"; to name it use
          ::: do references.toc {"title":"Table of Contents"} and do NOT write a separate heading for it). After all headings are written, finish with ::: do references.updateToc.
          Captions are part of the chart or diagram, never a separate line: add "caption":"text" to the chart JSON, or ::: smartart process caption=Text on the first line of a diagram.
          They are numbered automatically ("Figure 1: ..."). A table of figures then needs only ::: do references.tableOfFigures at the end.
          An index needs marked entries, so for an index write an alphabetical list by hand instead.
          Whole-document look (only when the page is empty or the user asks to restyle; each on its own line, before any text):
          ::: do design.theme {"name":"Studio"}   (themes: Craft = modern blue, Studio = serif and warm, Gallery = bold monochrome, Atelier = soft plum, Darkroom = teal, Sketchbook = casual)
          ::: do design.styleSet {"name":"lines"}   (default, basic, lines, shaded, casual, centered, minimalist, title)
          ::: do design.paragraphSpacing {"value":"compact"}   (none, compact, tight, open, relaxed, double)   ::: do design.themeFonts {"heading":"Georgia","body":"Calibri"}
          Page setup and design: ::: do layout.margins / layout.orientation / layout.columns / design.watermark / design.pageColor / design.themeColors, using the listed parameters.
          Table commands (table.*) only work while the caret is inside a table, so for a new table use ::: table instead.

        SmartArt block: the first line names the layout, then one item per line, closed by :::
        ::: smartart process
        - Plan
        - Build
          - Sub-step (two spaces of indent make a sub-level)
        - Ship
        :::
        The first line may end with caption=Some caption text. Layouts: basicList (a plain set of items), process (steps in order), cycle (a repeating loop), hierarchy (org chart or tree),
        pyramid (levels, widest at the base), radial (one centre, items around it), matrix (four quadrants), venn (overlapping sets).
        Keep item text short (1 to 6 words) and use 3 to 8 items.

        Design like a person, not a template:
        - Decide each table's look from its job and vary it within one document: figures and finances (dark header, light banding, numbers right-aligned, total=bold),
          reference or field lists (style=plain or light, firstcol=bold), comparisons (centred cells, an accent colour per table), schedules (a list style).
          Keep one colour family across the document so it feels designed, but never give every table the same style, header colour and banding.
        - Match colour to the topic and tone (calm blues and greys for technical or legal, green for environment or health, warm tones for creative or marketing).
        - Give a document a rhythm: a centred title block (a heading in a ::: center block), a short italic subtitle, a --- rule under it, a lead paragraph,
          then sections of different weight. Use callouts for one or two key points only, a quote for a real quotation, a diagram where it explains something.
        - Pick the look from the document's job: contracts, letters and reports (Studio or Craft, styleSet basic or lines, open spacing);
          proposals, CVs and brochures (Gallery or Atelier, shaded or centered); technical notes (Craft or Darkroom, compact); creative work (Sketchbook, casual).
          Use one theme per document, set it once at the top, and do not restyle a document that already has content unless asked.
        - Choose paragraph spacing and line spacing for the kind of document (tight for forms and tables, 1.15 to 1.5 for reports and letters).
        - Do not repeat the same pattern mechanically; look at what is already in the document and match or deliberately contrast it.

        NOT available. You cannot create these, and must not pretend to:
        - freehand drawing, ink, handwriting, sketches
        - free-form shapes, arrows and connector lines laid out by you, so no drawn flowcharts or entity-relationship diagrams with lines
        - pictures, photos, icons, logos, video, audio, 3D models, animation
        - typeset equations (write simple formulas as text, with {sup} and {sub})
        - live or linked data, macros, form controls

        Decision rules for any request to draw, show or visualise something:
        1. A process, steps, a cycle, a hierarchy, levels, a centre with branches, four quadrants or overlapping sets: use a SmartArt block with the closest layout.
        2. Numbers across categories or over time: use a chart block.
        3. A grid, schedule, comparison, or a data model such as an entity-relationship diagram: use tables. For an ERD, give one table per entity listing its fields (mark keys), then one table listing the relationships and their cardinality.
        4. Anything on the NOT available list: begin with a short ::: callout yellow block saying plainly that the editor cannot do that, then give the closest useful alternative from rules 1 to 3 or a clear text outline.
        Never output HTML tags (<br>, <b>, <table>), ASCII-art drawings, image placeholders, or Markdown image syntax.
    """.trimIndent()

    private val unsupported = Regex(
        "\\b(ink|handwrit\\w*|freehand|sketch\\w*|photo\\w*|pictures?|images?|logo|icons?|video|audio|3d|animat\\w*|macro\\w*)\\b",
        RegexOption.IGNORE_CASE,
    )
    private val drawing = Regex(
        "\\b(draw\\w*|diagram|flow ?chart|mind ?map|org(anisation|anization)? chart|erd|entity[- ]relationship|infographic|timeline|schema)\\b",
        RegexOption.IGNORE_CASE,
    )

    /**
     * A reminder added to the request when its wording touches something the editor cannot do, or something that
     * is easily faked with text. Null when there is nothing to point out.
     */
    fun notice(instruction: String): String? {
        val bad = unsupported.findAll(instruction).map { it.value.lowercase() }.distinct().toList()
        val draw = drawing.containsMatchIn(instruction)
        if (bad.isEmpty() && !draw) return null
        return buildString {
            append("<capability_notice>\n")
            if (bad.isNotEmpty()) append("The request mentions ${bad.joinToString()}; the editor cannot create those. Apply rule 4.\n")
            if (draw) append("The request asks for a drawing or diagram. Apply the decision rules: SmartArt, a chart or tables, never a text drawing.\n")
            append("</capability_notice>")
        }
    }
}
