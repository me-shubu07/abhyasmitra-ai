"""Text extraction for PDF, DOCX and image uploads, including optional OCR."""

from __future__ import annotations

import importlib.util
import logging
import shutil
from dataclasses import dataclass, field
from pathlib import Path

from ..errors import ExtractionError, ValidationError
from ..utils import clean_text

logger = logging.getLogger(__name__)

_OCR_LANG_MAP = {"eng": "eng", "hin": "hin", "mar": "mar"}


@dataclass
class ExtractionResult:
    text: str
    pages_processed: int = 0
    ocr_used: bool = False
    characters_extracted: int = 0
    warnings: list[str] = field(default_factory=list)


class Extractor:
    def __init__(
        self,
        *,
        ocr_languages: str = "eng+hin+mar",
        ocr_dpi: int = 200,
        tesseract_cmd: str = "",
        tessdata_dir: str = "",
    ) -> None:
        self.requested_ocr_languages = [
            part.strip() for part in ocr_languages.split("+") if part.strip()
        ]
        self.ocr_dpi = ocr_dpi
        self.tesseract_cmd = tesseract_cmd.strip() or None
        self.tessdata_dir = tessdata_dir.strip() or None
        self._ocr_checked = False
        self._ocr_available = False
        self._ocr_languages: list[str] = []
        self._ocr_message: str | None = None

    # ------------------------------------------------------------------- OCR
    def ocr_status(self) -> tuple[bool, list[str], str | None]:
        if self._ocr_checked:
            return self._ocr_available, self._ocr_languages, self._ocr_message
        self._ocr_checked = True
        if importlib.util.find_spec("pytesseract") is None:
            self._ocr_message = (
                "OCR is not available because pytesseract is not installed. "
                "Install it with: pip install pytesseract"
            )
            return False, [], self._ocr_message
        tesseract_binary = self.tesseract_cmd or shutil.which("tesseract")
        try:
            import pytesseract

            if self.tesseract_cmd:
                pytesseract.pytesseract.tesseract_cmd = self.tesseract_cmd
            version = pytesseract.get_tesseract_version()
            languages = pytesseract.get_languages(config=self._tess_config())
            self._ocr_languages = [lang for lang in languages if lang != "osd"]
            self._ocr_available = bool(self._ocr_languages)
            if not self._ocr_available:
                self._ocr_message = (
                    "The Tesseract binary was found but no language data is installed."
                )
            else:
                logger.info(
                    "OCR ready (Tesseract %s, languages: %s)",
                    version,
                    ", ".join(self._ocr_languages),
                )
        except Exception as exc:
            location = f" (searched binary: {tesseract_binary})" if tesseract_binary else ""
            self._ocr_message = (
                "Tesseract OCR is not installed or cannot be started"
                f"{location}. Install Tesseract and add it to PATH to read scanned "
                "images and scanned PDFs."
            )
            logger.info("OCR unavailable: %s", exc)
            self._ocr_available = False
        return self._ocr_available, self._ocr_languages, self._ocr_message

    def _tess_config(self) -> str:
        if self.tessdata_dir:
            return f'--tessdata-dir "{self.tessdata_dir}"'
        return ""

    def _ocr_image(self, image) -> str:
        available, languages, message = self.ocr_status()
        if not available:
            raise ExtractionError(
                "This document needs OCR, but OCR is not available on the backend. "
                + (message or "Install Tesseract OCR to process scanned files."),
                code="OCR_UNAVAILABLE",
            )
        import pytesseract

        wanted = [
            lang for lang in self.requested_ocr_languages if lang in languages
        ]
        if not wanted:
            wanted = [languages[0]] if languages else ["eng"]
        language_string = "+".join(wanted)
        try:
            return pytesseract.image_to_string(
                image,
                lang=language_string,
                config=self._tess_config(),
            )
        except Exception as exc:
            raise ExtractionError(
                "OCR could not read this image. Try a clearer scan or a text-based PDF.",
                details=str(exc),
                code="OCR_FAILED",
            ) from exc

    # --------------------------------------------------------------- extract
    def extract(self, path: Path, extension: str) -> ExtractionResult:
        extension = extension.lower().lstrip(".")
        if not path.is_file():
            raise ValidationError("The uploaded file is no longer available on the server.")
        if extension == "pdf":
            return self._extract_pdf(path)
        if extension == "docx":
            return self._extract_docx(path)
        if extension in {"jpg", "jpeg", "png"}:
            return self._extract_image(path)
        raise ValidationError(f"Unsupported file type: {extension}")

    def _extract_pdf(self, path: Path) -> ExtractionResult:
        text_parts: list[str] = []
        page_count = 0
        ocr_used = False
        warnings: list[str] = []
        opened = False

        try:
            import fitz  # PyMuPDF

            with fitz.open(path) as document:
                page_count = document.page_count
                for page in document:
                    text = page.get_text("text") or ""
                    if len(text.strip()) < 25:
                        available, _languages, message = self.ocr_status()
                        if available:
                            try:
                                pixmap = page.get_pixmap(dpi=self.ocr_dpi)
                                from PIL import Image

                                image = Image.frombytes(
                                    "RGB", (pixmap.width, pixmap.height), pixmap.samples
                                )
                                ocr_text = self._ocr_image(image)
                                if ocr_text.strip():
                                    text = ocr_text
                                    ocr_used = True
                            except ExtractionError as exc:
                                warnings.append(exc.message)
                                logger.warning("OCR failed for page: %s", exc)
                        elif message:
                            warnings.append(message)
                    if text.strip():
                        text_parts.append(text)
            opened = True
        except Exception as exc:
            logger.warning("PyMuPDF failed for %s: %s", path.name, exc)

        if not opened:
            text_parts = self._extract_pdf_with_pypdf(path, warnings)
            page_count = len(text_parts)

        text = clean_text("\n\n".join(text_parts))
        if len(text) < 40:
            if not self.ocr_status()[0]:
                raise ExtractionError(
                    "This PDF has no selectable text. It looks like a scanned document, "
                    "and OCR is not available on the backend. Install Tesseract OCR, or "
                    "upload a text-based PDF.",
                    code="SCANNED_PDF",
                    details=self.ocr_status()[2],
                )
            raise ExtractionError(
                "No readable text was found in this PDF. Please upload a clearer scan.",
                code="EMPTY_PDF",
            )

        if not page_count:
            page_count = max(1, len(text) // 3000)
        return ExtractionResult(
            text=text,
            pages_processed=page_count,
            ocr_used=ocr_used,
            characters_extracted=len(text),
            warnings=warnings,
        )

    def _extract_pdf_with_pypdf(self, path: Path, warnings: list[str]) -> list[str]:
        try:
            from pypdf import PdfReader

            reader = PdfReader(str(path))
            pages: list[str] = []
            for page in reader.pages:
                try:
                    pages.append(page.extract_text() or "")
                except Exception as exc:
                    warnings.append(f"One PDF page could not be read: {exc}")
            return pages
        except Exception as exc:
            raise ExtractionError(
                "The PDF could not be opened. It may be corrupted or password protected.",
                details=str(exc),
                code="PDF_READ_FAILED",
            ) from exc

    def _extract_docx(self, path: Path) -> ExtractionResult:
        try:
            import docx

            document = docx.Document(str(path))
        except Exception as exc:
            raise ExtractionError(
                "The DOCX file could not be opened. It may be corrupted or password protected.",
                details=str(exc),
                code="DOCX_READ_FAILED",
            ) from exc

        parts: list[str] = []
        for paragraph in document.paragraphs:
            if paragraph.text.strip():
                parts.append(paragraph.text)
        for table in document.tables:
            for row in table.rows:
                cells = [cell.text.strip() for cell in row.cells if cell.text.strip()]
                if cells:
                    parts.append(" | ".join(cells))

        text = clean_text("\n".join(parts))
        if len(text) < 40:
            raise ExtractionError(
                "This DOCX file does not contain enough readable text.",
                code="EMPTY_DOCX",
            )
        pages = max(1, round(len(text) / 3000))
        return ExtractionResult(
            text=text,
            pages_processed=pages,
            characters_extracted=len(text),
        )

    def _extract_image(self, path: Path) -> ExtractionResult:
        available, _languages, message = self.ocr_status()
        if not available:
            raise ExtractionError(
                "Image uploads need OCR, but OCR is not available on the backend. "
                + (message or "Install Tesseract OCR and try again."),
                code="OCR_UNAVAILABLE",
            )
        try:
            from PIL import Image

            with Image.open(path) as image:
                image = image.convert("RGB")
                text = self._ocr_image(image)
        except ExtractionError:
            raise
        except Exception as exc:
            raise ExtractionError(
                "The image could not be read. Please upload a JPG or PNG scan.",
                details=str(exc),
                code="IMAGE_READ_FAILED",
            ) from exc

        text = clean_text(text)
        if len(text) < 40:
            raise ExtractionError(
                "OCR could not find enough readable text in this image. "
                "Try a sharper, straight scan with good lighting.",
                code="EMPTY_IMAGE",
            )
        return ExtractionResult(
            text=text,
            pages_processed=1,
            ocr_used=True,
            characters_extracted=len(text),
        )
