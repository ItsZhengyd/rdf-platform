package com.rdfplatform.capability;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static com.rdfplatform.capability.CapabilityModels.Person;

@RestController
@RequestMapping("/api/people")
public class PeopleController {
    private final PeopleRepository repository;

    public PeopleController(PeopleRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    public List<Person> list() {
        return repository.findAll();
    }
}
