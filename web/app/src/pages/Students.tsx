import { useQuery } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { Link, useSearchParams } from "react-router";
import { graphql } from "../api/graphql";
import type { Page, SchoolClass, StudentRow } from "../api/types";
import { ExportLinks } from "../components/Exports";
import { SelectField, TextField } from "../components/Field";
import { LedgerTable } from "../components/LedgerTable";
import { Balance } from "../components/Money";
import { PageHeader } from "../components/PageHeader";
import { Pagination } from "../components/Pagination";
import { Empty, ErrorState, Loading } from "../components/States";

const STUDENTS = `query($search: String, $classId: ID, $page: Int!) {
  classes { id name }
  students(search: $search, classId: $classId, page: $page, size: 25) {
    page size total
    items { id admissionNumber fullName className active balanceMinor }
  }
}`;

export function Students() {
  const [params, setParams] = useSearchParams();
  const page = Math.max(0, Number(params.get("page") ?? 0) || 0);
  const search = params.get("search") || undefined;
  const classId = params.get("classId") || undefined;
  const [draft, setDraft] = useState({ search: search ?? "", classId: classId ?? "" });
  const query = useQuery({
    queryKey: ["students", search, classId, page],
    queryFn: () => graphql<{ classes: SchoolClass[]; students: Page<StudentRow> }>(STUDENTS, { search, classId, page }),
  });
  const apply = (event: FormEvent) => {
    event.preventDefault();
    const next = new URLSearchParams();
    if (draft.search.trim()) next.set("search", draft.search.trim());
    if (draft.classId) next.set("classId", draft.classId);
    setParams(next);
  };
  const data = query.data?.students;
  return (
    <>
      <PageHeader
        title="Students"
        description="Every student, their class and what their family owes."
        actions={<ExportLinks report="students" filters={{ search, classId }} what="the students shown" />}
      />
      <div className="filters-box">
      <form className="filters" onSubmit={apply} aria-label="Find students">
        <TextField
          className="field--wide"
          label="Name or admission number"
          type="search"
          value={draft.search}
          onChange={(e) => setDraft({ ...draft, search: e.target.value })}
        />
        <SelectField label="Class" value={draft.classId} onChange={(e) => setDraft({ ...draft, classId: e.target.value })}>
          <option value="">All classes</option>
          {query.data?.classes.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name}
            </option>
          ))}
        </SelectField>
        <button type="submit" className="button filters__submit">
          Find
        </button>
      </form>
      </div>
      {query.isPending && <Loading what="students" />}
      {query.isError && <ErrorState error={query.error} onRetry={() => query.refetch()} />}
      {data && data.total === 0 && <Empty title="No students match">Check the spelling, or search by admission number.</Empty>}
      {data && data.total > 0 && (
        <section className="stack" aria-label="Students found">
          <LedgerTable
            caption="Students, by admission number"
            captionHidden
            rowKey={(s) => s.id}
            rows={data.items}
            compact={(s) => ({
              to: "/students/" + s.id,
              title: s.fullName,
              figure: <Balance minor={s.balanceMinor} />,
              detail: [s.admissionNumber, s.className, s.active ? null : "Left"].filter(Boolean).join(" · "),
            })}
            columns={[
              { key: "admission", header: "Admission", cell: (s) => <span className="figures">{s.admissionNumber}</span> },
              { key: "name", header: "Student", rowHeader: true, cell: (s) => <Link to={"/students/" + s.id}>{s.fullName}</Link> },
              { key: "class", header: "Class", cell: (s) => s.className ?? <span className="muted">None</span> },
              { key: "status", header: "Status", cell: (s) => (s.active ? "At school" : "Left") },
              { key: "balance", header: "Balance", numeric: true, cell: (s) => <Balance minor={s.balanceMinor} /> },
            ]}
          />
          <Pagination
            page={data.page}
            size={data.size}
            total={data.total}
            label="students"
            onPage={(next) => {
              const copy = new URLSearchParams(params);
              if (next === 0) copy.delete("page");
              else copy.set("page", String(next));
              setParams(copy);
            }}
          />
        </section>
      )}
    </>
  );
}
