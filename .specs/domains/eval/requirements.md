# eval — Requirements (as-built)

What the document slice guarantees today, with evidence. The question-set run against the service arrives with stage v1.

| ID | Capability | Evidence |
|---|---|---|
| [REQ-EVAL-01] | The same source files always give the same documents, questions and split; a source file with another SHA-256 is refused | `eval/build_slice.py:71`, `eval/build_slice.py:145-153`, `eval/test_build_slice.py` |
| [REQ-EVAL-02] | Every reference document of an answerable question is in the slice; a missing or oversized one stops the build | `eval/test_build_slice.py` |
| [REQ-EVAL-03] | 60 single-document questions become unanswerable by leaving out their document, and near copies of those documents are reported | `eval/build_slice.py:130`, `eval/test_build_slice.py` |
| [REQ-EVAL-05] | One command loads the slice into a running stack and can be stopped and started again; NUL characters become U+FFFD, because Postgres cannot store them | `eval/load.py`, `eval/test_load.py` |
| [REQ-EVAL-04] | The licence, citation and "never train on this" marker travel with the data | `eval/build_slice.py:29` |
